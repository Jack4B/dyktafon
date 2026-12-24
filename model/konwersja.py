"""
Robi z modelu shefowl/parakeet-tdt-0.6b-pl pliki, które czyta aplikacja (sherpa-onnx, int8).

    python konwersja.py parakeet-tdt-0.6b-pl.nemo KATALOG

Według scripts/nemo/parakeet-tdt-0.6b-v3 z k2-fsa/sherpa-onnx (Apache 2.0).
Dwa kroki w osobnych procesach, bo razem nie mieszczą się w 16 GB pamięci.
"""
import os
import subprocess
import sys
from pathlib import Path

NAMES = ("decoder", "joiner", "encoder")


def constants(state):
    """
    Dwie rzeczy eksport liczy w float32 i wychodzą mu inaczej na różnych procesorach, a aplikacja sprawdza sumę pliku.
    Liczymy je w float64 z działań, które każdy procesor zaokrągla tak samo.
    """
    from decimal import Decimal, getcontext

    import numpy as np

    out = {}
    # Splot połączony z normalizacją, która po nim następuje.
    for i in range(24):
        layer = f"encoder.layers.{i}.conv."
        get = lambda name: state[layer + name].numpy().astype(np.float64)  # noqa: E731
        scale = get("batch_norm.weight") / np.sqrt(get("batch_norm.running_var") + 1e-5)
        weight = get("depthwise_conv.weight") * scale[:, None, None]
        bias = state.get(layer + "depthwise_conv.bias")
        bias = 0.0 if bias is None else bias.numpy().astype(np.float64)
        out[f"w{i}"] = weight.astype(np.float32)
        out[f"b{i}"] = ((bias - get("batch_norm.running_mean")) * scale + get("batch_norm.bias")).astype(np.float32)
    # Kodowanie pozycji od 4999 do -4999.
    getcontext().prec = 40
    step = np.array([float((-Decimal(k) * Decimal(10000).ln() / 1024).exp()) for k in range(0, 1024, 2)])
    angle = np.arange(4999, -5000, -1, dtype=np.float64)[:, None] * step
    table = np.empty((1, 9999, 1024), np.float32)
    table[0, :, 0::2] = np.sin(angle)
    table[0, :, 1::2] = np.cos(angle)
    out["pozycje"] = table
    np.savez("stale.npz", **out)


def export(source: Path):
    import torch

    # Nowy PyTorch schował tę funkcję, a NeMo dalej jej szuka.
    if not hasattr(torch.jit, "script"):
        from torch.jit._script import script

        torch.jit.script = script
    import nemo.collections.asr as nemo_asr

    with torch.no_grad():
        model = nemo_asr.models.ASRModel.restore_from(str(source), map_location="cpu").eval()
        with open("tokens.txt", "w", encoding="utf-8") as f:
            for i, token in enumerate([*model.joint.vocabulary, "<blk>"]):
                f.write(f"{token} {i}\n")
        for name in NAMES:
            if name == "encoder":
                constants({k: v.clone() for k, v in model.state_dict().items() if ".conv." in k})
            getattr(model, "joint" if name == "joiner" else name).export(f"{name}.onnx")


def put_constants(graph):
    import numpy as np
    from onnx import numpy_helper

    ready = np.load("stale.npz")
    tensors = {t.name: t for t in graph.initializer}

    def replace(tensor, value, limit):
        old = numpy_helper.to_array(tensor)
        # Mają się różnić tylko zaokrągleniem. Większa różnica to błąd w przepisie.
        assert old.shape == value.shape and np.abs(old - value).max() < limit, tensor.name
        tensor.CopyFrom(numpy_helper.from_array(value, tensor.name))

    done = 0
    for node in graph.node:
        if node.op_type == "Conv" and "/depthwise_conv/" in node.name:
            i = int(node.name.split("layers.")[1].split("/")[0])
            replace(tensors[node.input[1]], ready[f"w{i}"], 1e-4)
            replace(tensors[node.input[2]], ready[f"b{i}"], 1e-4)
            done += 1
        elif node.op_type == "Constant" and list(node.attribute[0].t.dims) == [1, 9999, 1024]:
            replace(node.attribute[0].t, ready["pozycje"], 2e-3)
            done += 1
    assert done == 25, done


def shrink():
    import onnx
    from onnxruntime.quantization import QuantType, quantize_dynamic

    convs = [n.name for n in onnx.load("encoder.onnx", load_external_data=False).graph.node if n.op_type == "Conv"]
    # Te warstwy tracą na int8 najwięcej dokładności, a ważą mało.
    keep = [n for n in convs if "/depthwise_conv/" in n or n.startswith("/pre_encode/")]
    assert len(keep) == 29, len(keep)
    for name in NAMES:
        encoder = name == "encoder"
        quantize_dynamic(
            f"{name}.onnx", f"{name}.int8.onnx",
            weight_type=QuantType.QUInt8 if encoder else QuantType.QInt8, nodes_to_exclude=keep if encoder else [],
        )
    model = onnx.load("encoder.int8.onnx")
    del model.metadata_props[:]
    for key, value in {
        "vocab_size": 8192, "normalize_type": "per_feature", "pred_rnn_layers": 2, "pred_hidden": 640,
        "subsampling_factor": 8, "model_type": "EncDecRNNTBPEModel", "version": "2", "model_author": "NeMo",
        "url": "https://huggingface.co/shefowl/parakeet-tdt-0.6b-pl",
        "comment": "Only the transducer branch is exported", "feat_dim": 128,
    }.items():
        entry = model.metadata_props.add()
        entry.key, entry.value = key, str(value)
    put_constants(model.graph)
    onnx.save(model, "encoder.int8.onnx")


if __name__ == "__main__":
    if sys.argv[1] == "--zmniejsz":
        shrink()
    else:
        nemo = Path(sys.argv[1]).resolve()
        me = Path(__file__).resolve()
        os.makedirs(sys.argv[2], exist_ok=True)
        os.chdir(sys.argv[2])
        if os.fork() == 0:
            export(nemo)
            os._exit(0)
        assert os.wait()[1] == 0, "eksport się nie udał"
        subprocess.run([sys.executable, str(me), "--zmniejsz"], check=True)

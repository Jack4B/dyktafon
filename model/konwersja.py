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

# Te same bajty na każdym procesorze: bez tego sinusy w kodowaniu pozycji zależą od AVX2/AVX-512.
os.environ.update(
    ATEN_CPU_CAPABILITY="default", MKL_CBWR="COMPATIBLE", ONEDNN_MAX_CPU_ISA="SSE41", OMP_NUM_THREADS="1",
    NPY_DISABLE_CPU_FEATURES="AVX2 FMA3 AVX512F AVX512CD AVX512_SKX AVX512_CLX AVX512_CNL AVX512_ICL AVX512_SPR",
)

NAMES = ("decoder", "joiner", "encoder")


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
            getattr(model, "joint" if name == "joiner" else name).export(f"{name}.onnx")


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

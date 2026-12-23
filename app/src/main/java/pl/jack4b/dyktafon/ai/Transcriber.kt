package pl.jack4b.dyktafon.ai

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable
import java.io.File
import pl.jack4b.dyktafon.audio.AudioDecoder
import pl.jack4b.dyktafon.data.Word

/**
 * Parakeet TDT v3 na procesorze. Detektor mowy odrzuca ciszę, zanim trafi do modelu,
 * a wynik wychodzi porcjami do ok. 24 s, więc przerwana praca traci najwyżej jedną porcję.
 */
class Transcriber(context: Context, models: ModelStore, threads: Int) : Closeable {
    private val recognizer = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = models.file(ModelSpec.SPEECH, "encoder.int8.onnx").path,
                    decoder = models.file(ModelSpec.SPEECH, "decoder.int8.onnx").path,
                    joiner = models.file(ModelSpec.SPEECH, "joiner.int8.onnx").path,
                ),
                tokens = models.file(ModelSpec.SPEECH, "tokens.txt").path,
                modelType = "nemo_transducer",
                numThreads = threads,
                provider = "cpu",
            ),
        ),
    )
    private val vad = Vad(
        assetManager = context.assets,
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "silero_vad.onnx",
                threshold = 0.4f,
                minSilenceDuration = 0.4f,
                minSpeechDuration = 0.2f,
                windowSize = WINDOW,
                maxSpeechDuration = 20f,
            ),
            sampleRate = RATE,
            numThreads = 1,
            provider = "cpu",
        ),
    )

    /**
     * @param startMs miejsce wznowienia
     * @param onChunk nowe słowa oraz pozycja, do której wszystko jest już zapisane
     */
    suspend fun transcribe(file: File, startMs: Long, onChunk: suspend (List<Word>, Long) -> Unit) {
        vad.reset()
        val chunk = SpeechChunk()

        suspend fun emit() {
            if (chunk.isEmpty) return
            val from = startMs + chunk.start * 1000L / RATE
            val to = startMs + chunk.end * 1000L / RATE
            onChunk(recognize(chunk.samples(), from, to), to)
            chunk.clear()
        }

        suspend fun collect() {
            while (!vad.empty()) {
                val s = vad.front()
                vad.pop()
                if (!chunk.accepts(s.start, s.samples.size)) emit()
                chunk.add(s.start, s.samples)
            }
        }

        var pending = FloatArray(0)
        AudioDecoder.decode(file, RATE, startMs) { pcm ->
            pending += pcm
            var i = 0
            while (i + WINDOW <= pending.size) {
                vad.acceptWaveform(pending.copyOfRange(i, i + WINDOW))
                i += WINDOW
                collect()
            }
            pending = pending.copyOfRange(i, pending.size)
        }
        vad.flush()
        collect()
        emit()
    }

    private fun recognize(samples: FloatArray, fromMs: Long, toMs: Long): List<Word> {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, RATE)
            recognizer.decode(stream)
            val r = recognizer.getResult(stream)
            return tokensToWords(r.tokens.toList(), r.timestamps.map { fromMs + (it * 1000).toLong() }, toMs)
        } finally {
            stream.release()
        }
    }

    override fun close() {
        vad.release()
        recognizer.release()
    }

    private companion object {
        const val RATE = 16_000
        const val WINDOW = 512
    }
}

/** Łączy sąsiednie wypowiedzi w dłuższą porcję: model rozumie więcej kontekstu, a czasy się zgadzają. */
internal class SpeechChunk(private val maxSamples: Int = 24 * 16_000, private val maxGap: Int = 2 * 16_000) {
    var start = 0
        private set
    private var parts = ArrayList<Pair<Int, FloatArray>>()

    val isEmpty get() = parts.isEmpty()
    val end get() = parts.lastOrNull()?.let { it.first + it.second.size } ?: 0

    fun accepts(at: Int, size: Int) = isEmpty || (at - end <= maxGap && at + size - start <= maxSamples)

    fun add(at: Int, samples: FloatArray) {
        if (isEmpty) start = at
        parts += at to samples
    }

    fun samples(): FloatArray {
        val out = FloatArray(end - start)
        for ((at, s) in parts) s.copyInto(out, at - start)
        return out
    }

    fun clear() = parts.clear()
}

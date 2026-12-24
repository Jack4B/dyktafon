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
 * Parakeet TDT na procesorze. Detektor mowy odrzuca ciszę, zanim trafi do modelu,
 * a wynik wychodzi porcjami do ok. 24 s, więc przerwana praca traci najwyżej jedną porcję.
 */
class Transcriber(context: Context, models: ModelStore, threads: Int) : Closeable {
    private val spec = checkNotNull(models.speech) { "Najpierw pobierz model w ustawieniach" }
    private val recognizer = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = models.file(spec, "encoder.int8.onnx").path,
                    decoder = models.file(spec, "decoder.int8.onnx").path,
                    joiner = models.file(spec, "joiner.int8.onnx").path,
                ),
                tokens = models.file(spec, "tokens.txt").path,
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
        val audio = AudioWindow(60 * RATE)
        val chunk = SpeechChunk()
        var usedTo = 0

        // Model dostaje oryginalny dźwięk z marginesem: doklejana cisza i ostre cięcia gubiły początki słów.
        suspend fun emit(next: Int) {
            if (chunk.isEmpty) return
            val from = maxOf(chunk.start - PAD, usedTo)
            val to = minOf(chunk.end + PAD, (chunk.end + next) / 2, audio.end).coerceAtLeast(chunk.end)
            onChunk(recognize(audio.copy(from, to), startMs + from * 1000L / RATE, startMs + to * 1000L / RATE), startMs + to * 1000L / RATE)
            usedTo = to
            chunk.clear()
        }

        suspend fun collect() {
            while (!vad.empty()) {
                val s = vad.front()
                vad.pop()
                if (!chunk.accepts(s.start, s.samples.size)) emit(next = s.start)
                chunk.add(s.start, s.samples.size)
            }
        }

        var pending = FloatArray(0)
        AudioDecoder.decode(file, RATE, startMs) { pcm ->
            pending += pcm
            var i = 0
            while (i + WINDOW <= pending.size) {
                val window = pending.copyOfRange(i, i + WINDOW)
                audio.add(window)
                vad.acceptWaveform(window)
                i += WINDOW
                collect()
            }
            pending = pending.copyOfRange(i, pending.size)
        }
        vad.flush()
        collect()
        emit(next = Int.MAX_VALUE / 2)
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
        const val PAD = 300 * RATE / 1000
    }
}

/** Łączy sąsiednie wypowiedzi w dłuższą porcję, bo model lepiej rozumie słowa z kontekstem. */
internal class SpeechChunk(private val maxSamples: Int = 24 * 16_000, private val maxGap: Int = 2 * 16_000) {
    var start = 0
        private set
    var end = 0
        private set
    var isEmpty = true
        private set

    fun accepts(at: Int, size: Int) = isEmpty || (at - end <= maxGap && at + size - start <= maxSamples)

    fun add(at: Int, size: Int) {
        if (isEmpty) start = at
        isEmpty = false
        end = at + size
    }

    fun clear() {
        isEmpty = true
    }
}

/** Ostatnie sekundy dźwięku w buforze kołowym, adresowane numerem próbki od początku. */
internal class AudioWindow(private val capacity: Int) {
    private val ring = FloatArray(capacity)
    var end = 0
        private set

    fun add(samples: FloatArray) {
        for (s in samples) ring[end++ % capacity] = s
    }

    fun copy(from: Int, to: Int): FloatArray {
        val first = maxOf(from, end - capacity, 0)
        return FloatArray((minOf(to, end) - first).coerceAtLeast(0)) { ring[(first + it) % capacity] }
    }
}

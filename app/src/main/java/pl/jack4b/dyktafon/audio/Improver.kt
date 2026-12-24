package pl.jack4b.dyktafon.audio

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfNetModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.SettingsStore

private const val RATE = OpusFileEncoder.SAMPLE_RATE

/** Model oddaje tyle samo próbek, ile dostał, tylko później. */
interface Denoiser : Closeable {
    val delay: Int
    fun run(samples: FloatArray): FloatArray
    fun flush(): FloatArray
}

/** DPDFNet-2 w pełnym paśmie 48 kHz. Mały, więc jedzie razem z aplikacją. */
class DpdfNet(context: Context) : Denoiser {
    private val net = OnlineSpeechDenoiser(
        context.assets,
        OnlineSpeechDenoiserConfig(
            OfflineSpeechDenoiserModelConfig(
                dpdfnet = OfflineSpeechDenoiserDpdfNetModelConfig(model = "dpdfnet2_48khz.onnx"),
                numThreads = 1, // drugi wątek w pomiarach nic nie dawał
            ),
        ),
    )
    override val delay = 40 * RATE / 1000

    override fun run(samples: FloatArray) = net.run(samples, RATE).samples
    override fun flush() = net.flush().samples
    override fun close() = net.release()
}

/**
 * Łagodne odszumianie: tło cichnie o 9 dB, ale nie znika. Pełne tłumienie zjadało w testach ciche słowa.
 * Oryginał domieszany próbka w próbkę, bez opóźnienia, więc nie powstaje pogłos.
 */
class GentleDenoiser(private val net: Denoiser, private val keep: Float = 0.355f) {
    private var dry = FloatArray(0)
    private var skip = net.delay

    fun process(samples: FloatArray): FloatArray {
        dry += samples
        return mix(net.run(samples))
    }

    fun finish(): FloatArray {
        val out = mix(net.run(FloatArray(net.delay))) + mix(net.flush())
        return out + dry.also { dry = FloatArray(0) }
    }

    private fun mix(wet: FloatArray): FloatArray {
        val from = minOf(skip, wet.size)
        skip -= from
        val n = minOf(wet.size - from, dry.size)
        val out = FloatArray(n) { wet[from + it] * (1 - keep) + dry[it] * keep }
        dry = dry.copyOfRange(n, dry.size)
        return out
    }
}

/** Poprawione wersje nagrań. Oryginał zostaje i to z niego robi się transkrypcja. */
class Improver(private val context: Context, private val library: Library, private val settings: SettingsStore) {
    /** Zapisuje odszumioną kopię obok oryginału i zwraca jej nazwę. */
    suspend fun clean(memo: Memo, onProgress: suspend (Long) -> Unit): String {
        val name = "${memo.id}-clean.ogg"
        DpdfNet(context).use { net ->
            val denoiser = GentleDenoiser(net)
            encode(memo, library.audioFile(memo), File(library.audioDir, name), denoiser::process, denoiser::finish, onProgress)
        }
        return name
    }

    /** Dźwięk dokładnie taki, jaki słychać w odtwarzaczu, do wysłania. */
    suspend fun render(memo: Memo, target: File) = withContext(Dispatchers.Default) {
        val filter = ToneFilter(RATE).apply { tone = memo.sound ?: Tone() }
        encode(memo, library.playedFile(memo), target, { it.copyOf().also(filter::process) }, { FloatArray(0) }) {}
    }

    private suspend fun encode(
        memo: Memo, source: File, target: File,
        change: (FloatArray) -> FloatArray, finish: () -> FloatArray, onProgress: suspend (Long) -> Unit,
    ) {
        if (!source.exists()) throw IOException("Brak pliku z dźwiękiem")
        val temp = File(target.path + TEMP)
        val encoder = OpusFileEncoder(temp, max(settings.get().quality.bitrate, MIN_BITRATE), durable = false)
        try {
            val framer = Framer(encoder::encode)
            var reported = 0L
            AudioDecoder.decode(source, RATE) { pcm ->
                framer.add(change(pcm))
                if (encoder.durationMs - reported >= 5_000) {
                    reported = encoder.durationMs
                    onProgress(minOf(reported, memo.durationMs))
                }
            }
            framer.add(finish())
            framer.finish()
            encoder.close()
            if (temp.length() == 0L || !temp.renameTo(target)) throw IOException("Nie da się zapisać poprawionego dźwięku")
        } finally {
            runCatching { encoder.close() }
            temp.delete()
        }
    }

    companion object {
        const val TEMP = ".tmp"

        /** Drugi raz kodowany dźwięk potrzebuje zapasu, inaczej słychać kompresję. */
        private const val MIN_BITRATE = 32_000
    }
}

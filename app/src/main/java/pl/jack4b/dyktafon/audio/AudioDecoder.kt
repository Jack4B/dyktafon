package pl.jack4b.dyktafon.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Dekoduje dowolny plik audio do mono float o zadanej częstotliwości, kawałek po kawałku. */
object AudioDecoder {
    suspend fun decode(file: File, rate: Int, startMs: Long = 0, sink: suspend (FloatArray) -> Unit) =
        PlainAudio.open(file)?.decode(rate, startMs, sink) ?: decode({ it.setDataSource(file.path) }, rate, startMs, sink)

    private suspend fun decode(
        open: (MediaExtractor) -> Unit,
        rate: Int,
        startMs: Long,
        sink: suspend (FloatArray) -> Unit,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            open(extractor)
            val track = soundTrack(extractor)
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            if (startMs > 0) extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            // Niektóre pliki mają kawałki większe niż domyślny bufor dekodera.
            val chunk = extractor.sampleSize.toInt()
            if (chunk > format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0)) format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, max(chunk, 1 shl 16))

            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler: Resampler? = null
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var heard = false
            var movedAt = System.nanoTime()
            while (true) {
                currentCoroutineContext().ensureActive()
                // Dekoder dostaje na zapas tyle, ile mieści. Karmiony po jednym kawałku głównie by czekał.
                while (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, max(0, extractor.sampleTime), 0)
                        extractor.advance()
                    }
                    movedAt = System.nanoTime()
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    continue
                }
                if (o < 0) {
                    if (System.nanoTime() - movedAt < STALL_NS) continue
                    // Niektóre dekodery oddają cały dźwięk, ale zapominają zgłosić koniec.
                    if (inputDone && heard) break
                    throw IOException("Dekoder ${format.getString(MediaFormat.KEY_MIME)} nie odpowiada")
                }
                if (info.size > 0) {
                    val pcm = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    pcm.position(info.offset).limit(info.offset + info.size)
                    val all = mono(pcm, encoding, channels)
                    // Po przewinięciu dekoder zaczyna trochę wcześniej: nadmiar odcinamy co do próbki.
                    val early = (startMs * 1000 - info.presentationTimeUs) * sampleRate / 1_000_000
                    val skip = early.coerceIn(0, all.size.toLong()).toInt()
                    if (skip < all.size) {
                        heard = true
                        val r = resampler ?: Resampler(sampleRate, rate).also { resampler = it }
                        sink(r.process(if (skip == 0) all else all.copyOfRange(skip, all.size)))
                    }
                }
                codec.releaseOutputBuffer(o, false)
                movedAt = System.nanoTime()
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            resampler?.let { sink(it.finish()) }
        } finally {
            codec?.let {
                runCatching { it.stop() }
                it.release()
            }
            extractor.release()
        }
    }

    /** Długość z nagłówka, a gdy go brakuje, z czasu ostatniego kawałka. */
    fun durationMs(file: File): Long {
        PlainAudio.open(file)?.let { return it.durationMs }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val track = soundTrack(extractor)
            val format = extractor.getTrackFormat(track)
            val us = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
            if (us > 0) return us / 1000
            extractor.selectTrack(track)
            var last = 0L
            do last = max(last, extractor.sampleTime) while (extractor.advance())
            return last / 1000
        } finally {
            extractor.release()
        }
    }

    private fun soundTrack(extractor: MediaExtractor) = (0 until extractor.trackCount).firstOrNull {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
    } ?: throw IOException("Plik nie zawiera dźwięku")

    /** Większość dekoderów oddaje 16 bitów, ale WAV i FLAC bywają 24-bitowe albo zmiennoprzecinkowe. */
    internal fun mono(pcm: ByteBuffer, encoding: Int, channels: Int): FloatArray {
        val out = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> pcm.asShortBuffer().let { b -> ShortArray(b.remaining()).also(b::get) }.let { x -> FloatArray(x.size) { x[it] / 32768f } }
            AudioFormat.ENCODING_PCM_FLOAT -> pcm.asFloatBuffer().let { b -> FloatArray(b.remaining()).also(b::get) }
            AudioFormat.ENCODING_PCM_32BIT -> pcm.asIntBuffer().let { b -> IntArray(b.remaining()).also(b::get) }.let { x -> FloatArray(x.size) { x[it] / 2147483648f } }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> ByteArray(pcm.remaining()).also(pcm::get).let { x ->
                FloatArray(x.size / 3) { ((x[it * 3 + 2].toInt() shl 16) or ((x[it * 3 + 1].toInt() and 0xFF) shl 8) or (x[it * 3].toInt() and 0xFF)) / 8388608f }
            }
            AudioFormat.ENCODING_PCM_8BIT -> ByteArray(pcm.remaining()).also(pcm::get).let { x -> FloatArray(x.size) { ((x[it].toInt() and 0xFF) - 128) / 128f } }
            else -> throw IOException("Nieznany zapis próbek: $encoding")
        }
        if (channels == 1) return out
        return FloatArray(out.size / channels) { f ->
            var sum = 0f
            for (c in 0 until channels) sum += out[f * channels + c]
            sum / channels
        }
    }

    /** Tyle czekamy na dekoder, który przestał oddawać dźwięk. Bez tego jeden zły plik blokuje całe wczytywanie. */
    private const val STALL_NS = 8_000_000_000L
}

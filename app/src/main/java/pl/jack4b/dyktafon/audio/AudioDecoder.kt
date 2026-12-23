package pl.jack4b.dyktafon.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.max
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Dekoduje dowolny plik audio do mono float o zadanej częstotliwości, kawałek po kawałku. */
object AudioDecoder {
    suspend fun decode(file: File, rate: Int, startMs: Long = 0, sink: suspend (FloatArray) -> Unit) =
        decode({ it.setDataSource(file.path) }, rate, startMs, sink)

    suspend fun decode(context: Context, uri: Uri, rate: Int, sink: suspend (FloatArray) -> Unit) =
        decode({ it.setDataSource(context, uri, null) }, rate, 0, sink)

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
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Plik nie zawiera dźwięku")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            if (startMs > 0) extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var resampler: Resampler? = null
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, max(0, extractor.sampleTime), 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    sampleRate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    continue
                }
                if (o < 0) continue
                if (info.size > 0) {
                    val pcm = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    pcm.position(info.offset).limit(info.offset + info.size)
                    val shorts = pcm.asShortBuffer()
                    val total = shorts.remaining() / channels
                    // Po przewinięciu dekoder zaczyna trochę wcześniej: nadmiar odcinamy co do próbki.
                    val early = (startMs * 1000 - info.presentationTimeUs) * sampleRate / 1_000_000
                    val skip = early.coerceIn(0, total.toLong()).toInt()
                    if (skip < total) {
                        val mono = FloatArray(total - skip) { f ->
                            var sum = 0
                            for (c in 0 until channels) sum += shorts.get((f + skip) * channels + c)
                            sum / (channels * 32768f)
                        }
                        val r = resampler ?: Resampler(sampleRate, rate).also { resampler = it }
                        sink(r.process(mono))
                    }
                }
                codec.releaseOutputBuffer(o, false)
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
}

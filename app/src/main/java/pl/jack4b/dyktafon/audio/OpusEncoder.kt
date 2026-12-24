package pl.jack4b.dyktafon.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 48 kHz mono PCM → plik Ogg Opus, systemowym koderem Androida. [durable] = zapis na bieżąco odporny na awarię, potrzebny przy nagrywaniu. */
class OpusFileEncoder(private val file: File, bitrate: Int, private val durable: Boolean = true) : Closeable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
    private val info = MediaCodec.BufferInfo()
    private var writer: OggOpusWriter? = null
    private var preSkip = 312
    private var frames = 0L
    private var closed = false

    val durationMs get() = frames * FRAME_MS
    val bytesWritten get() = writer?.bytesWritten ?: 0L

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME * 2)
        }
        // VBR daje mniejsze pliki przy tej samej jakości; nie każdy koder go zgłasza.
        val vbr = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            ?.encoderCapabilities?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) == true
        if (vbr) {
            format.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    /** Dokładnie jedna ramka 20 ms: koder oddaje wtedy jeden pakiet na bufor. */
    fun encode(frame: ShortArray) {
        require(frame.size == FRAME)
        while (true) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val buffer = codec.getInputBuffer(index)!!
                buffer.clear()
                buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(frame)
                codec.queueInputBuffer(index, 0, FRAME * 2, frames * FRAME_MS * 1000, 0)
                frames++
                break
            }
            drain(0)
        }
        drain(0)
    }

    private fun drain(timeoutUs: Long): Boolean {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, timeoutUs)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED ->
                    codec.outputFormat.getByteBuffer("csd-0")?.let { readPreSkip(it) }
                index < 0 -> return false
                else -> {
                    val data = codec.getOutputBuffer(index)!!
                    data.position(info.offset).limit(info.offset + info.size)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        readPreSkip(data)
                    } else if (info.size > 0) {
                        val packet = ByteArray(info.size).also { data.get(it) }
                        (writer ?: OggOpusWriter(file, preSkip, durable).also { writer = it }).write(packet)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                }
            }
        }
    }

    /** Nagłówek kodera bywa goły albo opakowany w „AOPUSHDR”; w obu przypadkach zawiera „OpusHead”. */
    private fun readPreSkip(csd: ByteBuffer) {
        val bytes = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("OpusHead")
        if (at >= 0 && at + 12 <= bytes.size) {
            preSkip = (bytes[at + 10].toInt() and 0xFF) or ((bytes[at + 11].toInt() and 0xFF) shl 8)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            val index = codec.dequeueInputBuffer(1_000_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, frames * FRAME_MS * 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(200_000)
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            writer?.close()
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val FRAME_MS = 20
        const val FRAME = SAMPLE_RATE / 1000 * FRAME_MS
    }
}

/** Dzieli dowolne kawałki dźwięku na ramki, których wymaga koder. */
class Framer(private val onFrame: (ShortArray) -> Unit) {
    private val frame = ShortArray(OpusFileEncoder.FRAME)
    private var filled = 0

    fun add(pcm: FloatArray) {
        var i = 0
        while (i < pcm.size) {
            val n = minOf(frame.size - filled, pcm.size - i)
            for (k in 0 until n) frame[filled + k] = (pcm[i + k] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            filled += n
            i += n
            if (filled == frame.size) emit()
        }
    }

    /** Końcówkę krótszą niż ramka dopełnia ciszą. */
    fun finish() {
        if (filled == 0) return
        frame.fill(0, filled)
        emit()
    }

    private fun emit() {
        onFrame(frame)
        filled = 0
    }
}

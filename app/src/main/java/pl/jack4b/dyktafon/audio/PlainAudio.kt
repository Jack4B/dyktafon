package pl.jack4b.dyktafon.audio

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Proste zapisy, których Android sam nie czyta: WAV z kompresją (A-law, µ-law, ADPCM ze starszych dyktafonów cyfrowych)
 * oraz AIFF, AU i CAF bez kompresji. Zwykły WAV zostaje systemowi.
 */
class PlainAudio private constructor(
    private val file: File, private val rate: Int, private val channels: Int,
    private val offset: Long, length: Long,
    /** Najmniejszy kawałek, który da się rozkodować osobno, i liczba próbek na kanał w środku. */
    private val block: Int, private val framesPerBlock: Int,
    private val unpack: (ByteBuffer) -> FloatArray,
) {
    private val blocks: Long

    init {
        if (rate !in 1_000..768_000 || channels !in 1..32 || block <= 0 || framesPerBlock <= 0) throw IOException("Uszkodzony nagłówek pliku")
        blocks = min(length, file.length() - offset).coerceAtLeast(0) / block
    }

    val durationMs get() = blocks * framesPerBlock * 1000 / rate

    suspend fun decode(outRate: Int, startMs: Long, sink: suspend (FloatArray) -> Unit) {
        val resampler = Resampler(rate, outRate)
        val startFrame = startMs * rate / 1000
        var at = startFrame / framesPerBlock
        var skip = (startFrame % framesPerBlock).toInt()
        val batch = max(1, 4096 / framesPerBlock)
        RandomAccessFile(file, "r").use { f ->
            f.seek(offset + at * block)
            while (at < blocks) {
                currentCoroutineContext().ensureActive()
                val n = min(batch.toLong(), blocks - at).toInt()
                val bytes = ByteArray(n * block)
                f.readFully(bytes)
                val out = FloatArray(n * framesPerBlock)
                for (b in 0 until n) {
                    val x = unpack(ByteBuffer.wrap(bytes, b * block, block).slice())
                    for (i in 0 until framesPerBlock) {
                        var sum = 0f
                        for (c in 0 until channels) sum += x[i * channels + c]
                        out[b * framesPerBlock + i] = sum / channels
                    }
                }
                sink(resampler.process(if (skip == 0) out else out.copyOfRange(min(skip, out.size), out.size)))
                skip = 0
                at += n
            }
        }
        sink(resampler.finish())
    }

    companion object {
        /** null = to nie jest żaden z tych zapisów, niech próbuje system. */
        fun open(file: File): PlainAudio? = RandomAccessFile(file, "r").use { f ->
            if (f.length() < 32) return null
            when (f.tag()) {
                "RIFF" -> wav(file, f)
                "FORM" -> aiff(file, f)
                ".snd" -> au(file, f)
                "caff" -> caf(file, f)
                else -> null
            }
        }

        private fun RandomAccessFile.tag() = ByteArray(4).also { readFully(it) }.toString(Charsets.ISO_8859_1)

        private fun wav(file: File, f: RandomAccessFile): PlainAudio? {
            f.readInt()
            if (f.tag() != "WAVE") return null
            var fmt: ByteBuffer? = null
            while (f.filePointer + 8 <= f.length()) {
                val tag = f.tag()
                val size = Integer.reverseBytes(f.readInt()).toLong() and 0xFFFFFFFFL
                val at = f.filePointer
                if (tag == "fmt ") {
                    if (size !in 16..4096) return null
                    fmt = ByteBuffer.wrap(ByteArray(size.toInt()).also { f.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
                } else if (tag == "data") {
                    val h = fmt ?: return null
                    val channels = h.getShort(2).toInt()
                    val rate = h.getInt(4)
                    val block = h.getShort(12).toInt() and 0xFFFF
                    var kind = h.getShort(0).toInt() and 0xFFFF
                    if (kind == 0xFFFE && h.capacity() >= 26) kind = h.getShort(24).toInt() and 0xFFFF
                    if (channels !in 1..32) return null
                    // Przerwane nagranie bywa zapisane z długością 0.
                    val length = if (size == 0L) Long.MAX_VALUE else size
                    return when (kind) {
                        6 -> samples(file, rate, channels, at, length, "alaw", 8, false)
                        7 -> samples(file, rate, channels, at, length, "ulaw", 8, false)
                        0x11 -> PlainAudio(file, rate, channels, at, length, block, 1 + (block - 4 * channels) * 2 / channels) { ima(it, channels) }
                        2 -> PlainAudio(file, rate, channels, at, length, block, 2 + (block - 7 * channels) * 2 / channels) { ms(it, channels) }
                        else -> null
                    }
                }
                f.seek(at + size + (size and 1))
            }
            return null
        }

        private fun aiff(file: File, f: RandomAccessFile): PlainAudio? {
            f.readInt()
            val type = f.tag()
            if (type != "AIFF" && type != "AIFC") return null
            var channels = 0
            var bits = 0
            var rate = 0
            var kind = "NONE"
            var data = -1L
            var length = 0L
            while (f.filePointer + 8 <= f.length() && (data < 0 || channels == 0)) {
                val tag = f.tag()
                val size = f.readInt().toLong() and 0xFFFFFFFFL
                val at = f.filePointer
                if (tag == "COMM") {
                    channels = f.readUnsignedShort()
                    f.readInt()
                    bits = f.readUnsignedShort()
                    // Częstotliwość jako 80-bitowa liczba zmiennoprzecinkowa.
                    val exponent = (f.readUnsignedShort() and 0x7FFF) - 16383
                    rate = ((f.readLong() ushr 1).toDouble() * 2.0.pow(exponent - 62)).toInt()
                    if (type == "AIFC") kind = f.tag()
                } else if (tag == "SSND") {
                    data = at + 8 + f.readInt()
                    length = size - 8
                }
                f.seek(at + size + (size and 1))
            }
            if (data < 0 || channels !in 1..32) return null
            return when (kind) {
                "NONE", "twos" -> samples(file, rate, channels, data, length, "int", bits, true)
                "sowt" -> samples(file, rate, channels, data, length, "int", bits, false)
                "fl32", "FL32" -> samples(file, rate, channels, data, length, "float", 32, true)
                "alaw", "ALAW" -> samples(file, rate, channels, data, length, "alaw", 8, true)
                "ulaw", "ULAW" -> samples(file, rate, channels, data, length, "ulaw", 8, true)
                else -> throw IOException("AIFF z nieznaną kompresją $kind")
            }
        }

        private fun au(file: File, f: RandomAccessFile): PlainAudio {
            val data = f.readInt().toLong()
            val size = f.readInt()
            val kind = f.readInt()
            val rate = f.readInt()
            val channels = f.readInt()
            val length = if (size <= 0) Long.MAX_VALUE else size.toLong()
            return when (kind) {
                1 -> samples(file, rate, channels, data, length, "ulaw", 8, true)
                2, 3, 4, 5 -> samples(file, rate, channels, data, length, "int", (kind - 1) * 8, true)
                6 -> samples(file, rate, channels, data, length, "float", 32, true)
                27 -> samples(file, rate, channels, data, length, "alaw", 8, true)
                else -> throw IOException("AU z nieznaną kompresją $kind")
            }
        }

        private fun caf(file: File, f: RandomAccessFile): PlainAudio? {
            f.readInt()
            var make: ((Long, Long) -> PlainAudio)? = null
            while (f.filePointer + 12 <= f.length()) {
                val tag = f.tag()
                val size = f.readLong()
                val at = f.filePointer
                if (tag == "desc") {
                    val rate = f.readDouble().toInt()
                    val kind = f.tag()
                    val flags = f.readInt()
                    f.readInt()
                    f.readInt()
                    val channels = f.readInt()
                    val bits = f.readInt()
                    val big = flags and 2 == 0
                    make = when (kind) {
                        "lpcm" -> { o, l -> samples(file, rate, channels, o, l, if (flags and 1 != 0) "float" else "int", bits, big) }
                        "alaw", "ulaw" -> { o, l -> samples(file, rate, channels, o, l, kind, 8, big) }
                        else -> throw IOException("CAF z nieznaną kompresją $kind")
                    }
                } else if (tag == "data") {
                    return make?.invoke(at + 4, if (size < 0) Long.MAX_VALUE else size - 4)
                }
                if (size < 0) return null
                f.seek(at + size)
            }
            return null
        }

        private fun samples(file: File, rate: Int, channels: Int, offset: Long, length: Long, kind: String, bits: Int, big: Boolean): PlainAudio {
            val one: (ByteBuffer) -> Float = when {
                kind == "alaw" -> { b -> alaw(b.get().toInt()) / 32768f }
                kind == "ulaw" -> { b -> ulaw(b.get().toInt()) / 32768f }
                kind == "float" && bits == 32 -> { b -> b.getFloat() }
                kind == "int" && bits == 8 -> { b -> b.get() / 128f }
                kind == "int" && bits == 16 -> { b -> b.getShort() / 32768f }
                kind == "int" && bits == 24 -> { b ->
                    val x = b.get().toInt()
                    val y = b.get().toInt() and 0xFF
                    val z = b.get().toInt()
                    (if (big) (x shl 16) or (y shl 8) or (z and 0xFF) else (z shl 16) or (y shl 8) or (x and 0xFF)) / 8388608f
                }
                kind == "int" && bits == 32 -> { b -> b.getInt() / 2147483648f }
                else -> throw IOException("Nieznany zapis próbek: $kind $bits")
            }
            val order = if (big) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
            return PlainAudio(file, rate, channels, offset, length, channels * bits / 8, 1) { b ->
                b.order(order)
                FloatArray(channels) { one(b) }
            }
        }

        private fun ulaw(byte: Int): Int {
            val u = byte.inv() and 0xFF
            val t = (((u and 0x0F) shl 3) + 0x84 shl ((u and 0x70) shr 4)) - 0x84
            return if (u and 0x80 != 0) -t else t
        }

        private fun alaw(byte: Int): Int {
            val a = (byte and 0xFF) xor 0x55
            val segment = (a and 0x70) shr 4
            var t = (a and 0x0F) shl 4
            t = if (segment == 0) t + 8 else (t + 0x108) shl (segment - 1)
            return if (a and 0x80 != 0) t else -t
        }

        private val IMA_INDEX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)
        private val IMA_STEP = intArrayOf(
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
            157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552,
            1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487,
            12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
        )

        private fun ima(b: ByteBuffer, channels: Int): FloatArray {
            b.order(ByteOrder.LITTLE_ENDIAN)
            val value = IntArray(channels)
            val index = IntArray(channels)
            val frames = 1 + (b.remaining() - 4 * channels) * 2 / channels
            val out = FloatArray(frames * channels)
            for (c in 0 until channels) {
                value[c] = b.getShort().toInt()
                index[c] = b.get().toInt().coerceIn(0, 88)
                b.get()
                out[c] = value[c] / 32768f
            }
            var from = 1
            while (from + 8 <= frames) {
                for (c in 0 until channels) for (k in 0 until 4) {
                    val byte = b.get().toInt() and 0xFF
                    for (half in 0..1) {
                        val code = if (half == 0) byte and 15 else byte shr 4
                        val step = IMA_STEP[index[c]]
                        var d = step shr 3
                        if (code and 1 != 0) d += step shr 2
                        if (code and 2 != 0) d += step shr 1
                        if (code and 4 != 0) d += step
                        value[c] = (if (code and 8 != 0) value[c] - d else value[c] + d).coerceIn(-32768, 32767)
                        index[c] = (index[c] + IMA_INDEX[code and 7]).coerceIn(0, 88)
                        out[(from + k * 2 + half) * channels + c] = value[c] / 32768f
                    }
                }
                from += 8
            }
            return out
        }

        private val MS_ADAPT = intArrayOf(230, 230, 230, 230, 307, 409, 512, 614, 768, 614, 512, 409, 307, 230, 230, 230)
        private val MS_FIRST = intArrayOf(256, 512, 0, 192, 240, 460, 392)
        private val MS_SECOND = intArrayOf(0, -256, 0, 64, 0, -208, -232)

        private fun ms(b: ByteBuffer, channels: Int): FloatArray {
            b.order(ByteOrder.LITTLE_ENDIAN)
            val kind = IntArray(channels) { b.get().toInt().coerceIn(0, 6) }
            val delta = IntArray(channels) { b.getShort().toInt() }
            val last = IntArray(channels) { b.getShort().toInt() }
            val before = IntArray(channels) { b.getShort().toInt() }
            val frames = 2 + b.remaining() * 2 / channels
            val out = FloatArray(frames * channels)
            for (c in 0 until channels) {
                out[c] = before[c] / 32768f
                out[channels + c] = last[c] / 32768f
            }
            var at = 2 * channels
            while (b.hasRemaining()) {
                val byte = b.get().toInt() and 0xFF
                for (code in intArrayOf(byte shr 4, byte and 15)) {
                    if (at >= out.size) break
                    val c = at % channels
                    val signed = if (code >= 8) code - 16 else code
                    val v = ((last[c] * MS_FIRST[kind[c]] + before[c] * MS_SECOND[kind[c]]) / 256 + signed * delta[c]).coerceIn(-32768, 32767)
                    before[c] = last[c]
                    last[c] = v
                    delta[c] = max(16, MS_ADAPT[code] * delta[c] / 256)
                    out[at++] = v / 32768f
                }
            }
            return out
        }
    }
}

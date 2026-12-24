package pl.jack4b.dyktafon.audio

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** Liczba próbek (48 kHz) w pakiecie Opus, odczytana z bajtu TOC (RFC 6716, rozdz. 3.1). */
fun opusPacketSamples(packet: ByteArray): Int {
    if (packet.isEmpty()) return 0
    val toc = packet[0].toInt() and 0xFF
    val config = toc shr 3
    val frame = when {
        config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
        config < 16 -> intArrayOf(480, 960)[config and 1]
        else -> intArrayOf(120, 240, 480, 960)[config and 3]
    }
    val count = when (toc and 3) {
        0 -> 1
        1, 2 -> 2
        else -> if (packet.size > 1) packet[1].toInt() and 0x3F else 0
    }
    return frame * count
}

/**
 * Zapisuje pakiety Opus wprost do pliku Ogg (RFC 3533, RFC 7845). Strona trafia na dysk co sekundę,
 * więc po ubiciu aplikacji plik nadal się odtwarza i ginie najwyżej ostatnia sekunda.
 * Nie ma pośredniego WAV-a, który zajmowałby kilkadziesiąt razy więcej.
 */
class OggOpusWriter(file: File, preSkip: Int = 312, private val durable: Boolean = true) : Closeable {
    private val out = FileOutputStream(file)
    private val serial = Random.nextInt()
    private var sequence = 0
    private var granule = 0L
    private val packets = ArrayList<ByteArray>()
    private var segments = 0
    private var samplesInPage = 0
    private var pagesSinceSync = 0
    private var closed = false

    var bytesWritten = 0L
        private set

    init {
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(1)
            .putShort(preSkip.toShort()).putInt(48_000).putShort(0).put(0)
        writePage(listOf(head.array()), 0, BOS)
        val vendor = "dyktafon".toByteArray()
        val tags = ByteBuffer.allocate(16 + vendor.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray()).putInt(vendor.size).put(vendor).putInt(0)
        writePage(listOf(tags.array()), 0, 0)
    }

    fun write(packet: ByteArray) {
        val lacing = packet.size / 255 + 1
        if (segments + lacing > 255) flushPage(0)
        packets += packet
        segments += lacing
        val samples = opusPacketSamples(packet)
        granule += samples
        samplesInPage += samples
        if (samplesInPage >= 48_000) flushPage(0)
    }

    private fun flushPage(flags: Int) {
        if (packets.isEmpty() && flags == 0) return
        writePage(packets, granule, flags)
        packets.clear()
        segments = 0
        samplesInPage = 0
        if (durable && ++pagesSinceSync >= 10) {
            pagesSinceSync = 0
            out.fd.sync()
        }
    }

    private fun writePage(content: List<ByteArray>, granulePosition: Long, flags: Int) {
        val lacing = content.sumOf { it.size / 255 + 1 }
        val page = ByteBuffer.allocate(27 + lacing + content.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        page.put("OggS".toByteArray()).put(0).put(flags.toByte())
            .putLong(granulePosition).putInt(serial).putInt(sequence++).putInt(0).put(lacing.toByte())
        for (p in content) {
            repeat(p.size / 255) { page.put(255.toByte()) }
            page.put((p.size % 255).toByte())
        }
        content.forEach { page.put(it) }
        page.putInt(22, crc(page.array()))
        out.write(page.array())
        bytesWritten += page.capacity()
    }

    override fun close() {
        if (closed) return
        closed = true
        out.use {
            flushPage(EOS)
            it.fd.sync()
        }
    }

    companion object {
        private const val BOS = 2
        private const val EOS = 4

        private val table = IntArray(256) { i ->
            var r = i shl 24
            repeat(8) { r = if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
            r
        }

        private fun crc(data: ByteArray): Int {
            var c = 0
            for (b in data) c = (c shl 8) xor table[((c ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
            return c
        }

        /** Długość nagrania odczytana z ostatniej całej strony, także w pliku uciętym awarią. */
        fun durationMs(file: File): Long {
            if (file.length() < 27) return 0
            RandomAccessFile(file, "r").use { f ->
                val size = minOf(f.length(), 256L * 1024).toInt()
                val tail = ByteArray(size)
                f.seek(f.length() - size)
                f.readFully(tail)
                for (i in size - 27 downTo 0) {
                    if (tail[i] != 'O'.code.toByte() || tail[i + 1] != 'g'.code.toByte() ||
                        tail[i + 2] != 'g'.code.toByte() || tail[i + 3] != 'S'.code.toByte()
                    ) continue
                    val granule = ByteBuffer.wrap(tail, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
                    if (granule > 0) return granule / 48
                }
            }
            return 0
        }
    }
}

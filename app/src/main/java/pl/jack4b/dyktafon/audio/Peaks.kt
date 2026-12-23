package pl.jack4b.dyktafon.audio

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Zbiera obwiednię do rysowania fali. Niezależnie od długości nagrania zapisuje najwyżej 160 bajtów. */
class PeakCollector {
    private val raw = ByteArrayOutputStream()
    private var peak = 0
    private var count = 0

    fun add(frame: ShortArray) {
        for (s in frame) {
            peak = max(peak, abs(s.toInt()))
            if (++count == WINDOW) {
                raw.write((sqrt(peak / 32768f) * 255).toInt().coerceIn(0, 255))
                peak = 0
                count = 0
            }
        }
    }

    fun result(): ByteArray {
        val all = raw.toByteArray()
        if (all.size <= BUCKETS) return all
        return ByteArray(BUCKETS) { b ->
            val from = b * all.size / BUCKETS
            val to = max(from + 1, (b + 1) * all.size / BUCKETS)
            (from until to).maxOf { all[it].toInt() and 0xFF }.toByte()
        }
    }

    private companion object {
        const val WINDOW = 4800 // 100 ms przy 48 kHz
        const val BUCKETS = 160
    }
}

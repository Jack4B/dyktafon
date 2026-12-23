package pl.jack4b.dyktafon.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Strumieniowa zmiana częstotliwości próbkowania: sinc z oknem Hanna, z filtrem przeciw aliasingowi. */
class Resampler(private val inRate: Int, private val outRate: Int) {
    private val step = inRate.toDouble() / outRate
    private val cutoff = min(1.0, outRate.toDouble() / inRate) * 0.95
    private val half = (16 * max(1.0, step)).toInt()
    private var buffer = FloatArray(half) // zera przed początkiem sygnału
    private var position = half.toDouble()

    // Jądro stablicowane: 512 punktów na próbkę wejścia.
    private val kernel = FloatArray((half + 1) * TABLE + 2) { i ->
        val x = i.toDouble() / TABLE
        if (x >= half) 0f else {
            val w = 0.5 + 0.5 * cos(PI * x / half)
            val s = if (x == 0.0) 1.0 else sin(PI * x * cutoff) / (PI * x * cutoff)
            (s * w * cutoff).toFloat()
        }
    }

    fun process(input: FloatArray): FloatArray {
        if (inRate == outRate) return input
        val data = buffer + input
        val out = FloatArray(((data.size - position) / step).toInt().coerceAtLeast(0) + 1)
        var n = 0
        while (position + half < data.size && n < out.size) {
            val center = floor(position).toInt()
            var sum = 0f
            for (i in max(0, center - half + 1)..min(data.size - 1, center + half)) {
                val d = position - i
                sum += data[i] * kernel[((if (d < 0) -d else d) * TABLE).toInt()]
            }
            out[n++] = sum
            position += step
        }
        val drop = max(0, floor(position).toInt() - half)
        buffer = data.copyOfRange(min(drop, data.size), data.size)
        position -= drop
        return out.copyOf(n)
    }

    /** Dopycha ciszą, żeby wyszły ostatnie próbki. */
    fun finish(): FloatArray = if (inRate == outRate) FloatArray(0) else process(FloatArray(half + 1))

    private companion object {
        const val TABLE = 512
    }
}

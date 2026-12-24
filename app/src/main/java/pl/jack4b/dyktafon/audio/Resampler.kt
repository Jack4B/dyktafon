package pl.jack4b.dyktafon.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Strumieniowa zmiana częstotliwości próbkowania: sinc z oknem Hanna, z filtrem przeciw aliasingowi. */
class Resampler(private val inRate: Int, private val outRate: Int) {
    private val divisor = gcd(inRate, outRate)
    private val phases = outRate / divisor
    private val advance = inRate / divisor
    private val half = (16 * max(1.0, inRate.toDouble() / outRate)).toInt()
    private val taps = 2 * half

    // Położenie próbki wyjścia względem wejścia powtarza się co [phases], więc całe jądro liczymy raz.
    private val kernel = if (inRate == outRate) FloatArray(0) else FloatArray(phases * taps).also { k ->
        val cutoff = min(1.0, outRate.toDouble() / inRate) * 0.95
        for (p in 0 until phases) for (t in 0 until taps) {
            val x = abs(p.toDouble() / phases - (t - half + 1))
            if (x >= half) continue
            val w = 0.5 + 0.5 * cos(PI * x / half)
            val s = if (x == 0.0) 1.0 else sin(PI * x * cutoff) / (PI * x * cutoff)
            k[p * taps + t] = (s * w * cutoff).toFloat()
        }
    }
    private var buffer = FloatArray(half) // zera przed początkiem sygnału
    private var center = half
    private var phase = 0

    fun process(input: FloatArray): FloatArray {
        if (inRate == outRate) return input
        val data = buffer + input
        val out = FloatArray((max(0, data.size - center).toLong() * phases / advance).toInt() + 2)
        val kernel = kernel
        val taps = taps
        var n = 0
        while (center + half < data.size) {
            var d = center - half + 1
            var k = phase * taps
            val end = k + taps
            var sum = 0f
            while (k < end) sum += data[d++] * kernel[k++]
            out[n++] = sum
            phase += advance
            center += phase / phases
            phase %= phases
        }
        val drop = min(max(0, center - half), data.size)
        buffer = data.copyOfRange(drop, data.size)
        center -= drop
        return out.copyOf(n)
    }

    /** Dopycha ciszą, żeby wyszły ostatnie próbki. */
    fun finish(): FloatArray = if (inRate == outRate) FloatArray(0) else process(FloatArray(half + 1))

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

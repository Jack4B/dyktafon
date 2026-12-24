package pl.jack4b.dyktafon.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import pl.jack4b.dyktafon.data.Transcript

/** Ustawienia korektora mowy. Zapisują się przy nagraniu, sam plik zostaje nietknięty. */
@Serializable
data class Tone(
    /** Poniżej tylu herców wycinamy dudnienie. 0 = nie ruszamy. */
    val rumbleHz: Int = 0,
    /** 300 Hz: tu zbiera się „mulenie” małych pomieszczeń. W decybelach. */
    val mud: Int = 0,
    /** 3 kHz: spółgłoski, czyli zrozumiałość. */
    val clarity: Int = 0,
    /** Od 7 kHz w górę: powietrze, ale też syczenie. */
    val air: Int = 0,
    /** Jak mocno wyrównywać głośność, 0–100. */
    val level: Int = 0,
) {
    val isFlat get() = this == Tone()

    fun encode() = Transcript.json.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): Tone? = text?.let { runCatching { Transcript.json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

enum class TonePreset(val label: String, val tone: Tone) {
    SPEECH("Mowa", Tone(90, -3, 4, 1, 60)),
    WATCH("Zegarek", Tone(130, -4, 6, 4, 85)),
    ROOM("Duża sala", Tone(110, -6, 5, 0, 100)),
}

/**
 * Korektor, wyrównywanie głośności i ogranicznik. Liczy próbka po próbce bez zaglądania w przód,
 * więc tak samo działa w trakcie słuchania i przy zapisie do pliku.
 */
class ToneFilter(private val rate: Int, private val channels: Int = 1) {
    var tone = Tone()
        set(value) {
            if (field == value) return
            field = value
            design()
        }

    private class Biquad(channels: Int) {
        var on = false
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        private val z1 = DoubleArray(channels)
        private val z2 = DoubleArray(channels)

        fun set(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
            this.b0 = b0 / a0; this.b1 = b1 / a0; this.b2 = b2 / a0; this.a1 = a1 / a0; this.a2 = a2 / a0
        }

        fun run(x: Double, c: Int): Double {
            val y = b0 * x + z1[c]
            z1[c] = b1 * x - a1 * y + z2[c]
            z2[c] = b2 * x - a2 * y
            return y
        }
    }

    private val cut = List(2) { Biquad(channels) }
    private val mud = Biquad(channels)
    private val clarity = Biquad(channels)
    private val air = Biquad(channels)
    private val chain = cut + mud + clarity + air

    // Wzory: Robert Bristow-Johnson, Audio EQ Cookbook.
    private fun design() {
        cut.forEachIndexed { i, f ->
            f.on = tone.rumbleHz > 0
            if (f.on) {
                val w = 2 * PI * tone.rumbleHz / rate
                val alpha = sin(w) / (2 * if (i == 0) 0.541 else 1.307) // razem Butterworth 4. rzędu
                val c = cos(w)
                f.set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
            }
        }
        peak(mud, 300.0, tone.mud, 0.9)
        peak(clarity, 3000.0, tone.clarity, 0.8)
        air.on = tone.air != 0 && rate > 16_000
        if (air.on) {
            val a = 10.0.pow(tone.air / 40.0)
            val w = 2 * PI * 7000 / rate
            val c = cos(w)
            val s = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0)
            air.set(
                a * (a + 1 + (a - 1) * c + s), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - s),
                a + 1 - (a - 1) * c + s, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - s,
            )
        }
    }

    private fun peak(f: Biquad, hz: Double, db: Int, q: Double) {
        f.on = db != 0
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / (2 * q)
        f.set(1 + alpha * a, -2 * cos(w), 1 - alpha * a, 1 + alpha / a, -2 * cos(w), 1 - alpha / a)
    }

    private val block = rate / 100
    private var inBlock = 0
    private var energy = 0.0
    private var floorDb = -60.0
    private var speechDb = Double.NaN
    private var gainDb = 0.0
    private var gain = 1.0
    private var slope = 0.0
    private var limit = 1.0
    private val release = exp(-1.0 / (0.08 * rate))

    /** Próbki kolejnych kanałów na przemian, zmieniane w miejscu. */
    fun process(x: FloatArray, size: Int = x.size) {
        var i = 0
        while (i + channels <= size) {
            var loudest = 0.0
            for (c in 0 until channels) {
                var y = x[i + c].toDouble()
                for (f in chain) if (f.on) y = f.run(y, c)
                energy += y * y / channels
                y *= gain
                x[i + c] = y.toFloat()
                loudest = maxOf(loudest, abs(y))
            }
            // Ogranicznik: natychmiast ściąga szczyt, potem puszcza przez ok. 80 ms.
            limit = minOf(1 - (1 - limit) * release, if (loudest > CEILING) CEILING / loudest else 1.0)
            if (limit < 1) for (c in 0 until channels) x[i + c] = (x[i + c] * limit).toFloat()
            gain += slope
            if (++inBlock == block) nextBlock()
            i += channels
        }
    }

    /** Co 10 ms: czy to mowa, jak głośna, i dokąd ma dojść wzmocnienie. Szum w przerwach nie podbija niczego. */
    private fun nextBlock() {
        val db = 10 * log10(energy / block + 1e-12)
        inBlock = 0
        energy = 0.0
        floorDb = if (db < floorDb) maxOf(db, -90.0) else minOf(floorDb + 0.02, -20.0)
        if (db > floorDb + 8 && db > -65) speechDb = if (speechDb.isNaN()) db else speechDb + (db - speechDb) * 0.012
        val want = if (speechDb.isNaN()) 0.0 else (TARGET - speechDb).coerceIn(-10.0, 22.0) * tone.level / 100
        gainDb += (want - gainDb).coerceIn(-0.3, 0.12)
        slope = (10.0.pow(gainDb / 20) - gain) / block
    }

    private companion object {
        const val TARGET = -20.0
        const val CEILING = 0.89 // −1 dB
    }
}

/** Barwa bieżącego nagrania. Zmiana suwaka działa od razu, bez ponownego wczytywania. */
object LiveTone {
    @Volatile var tone: Tone? = null
}

@OptIn(UnstableApi::class)
class ToneProcessor : BaseAudioProcessor() {
    private var filter: ToneFilter? = null
    private var samples = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET
        filter = ToneFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val out = replaceOutputBuffer(inputBuffer.remaining())
        val tone = LiveTone.tone
        val f = filter
        if (f == null || tone == null || tone.isFlat) {
            out.put(inputBuffer)
        } else {
            val n = inputBuffer.remaining() / 2
            if (samples.size < n) samples = FloatArray(n)
            for (i in 0 until n) samples[i] = inputBuffer.getShort() / 32768f
            f.tone = tone
            f.process(samples, n)
            for (i in 0 until n) out.putShort((samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }
}

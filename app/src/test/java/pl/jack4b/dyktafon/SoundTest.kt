package pl.jack4b.dyktafon

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.jack4b.dyktafon.audio.AudioDecoder
import pl.jack4b.dyktafon.audio.Denoiser
import pl.jack4b.dyktafon.audio.Framer
import pl.jack4b.dyktafon.audio.GentleDenoiser
import pl.jack4b.dyktafon.audio.OpusFileEncoder
import pl.jack4b.dyktafon.audio.PlainAudio
import pl.jack4b.dyktafon.audio.Tone
import pl.jack4b.dyktafon.audio.ToneFilter
import pl.jack4b.dyktafon.audio.TonePreset

class SoundTest {
    private val rate = 48_000
    private fun sine(hz: Double, level: Double, seconds: Double = 2.0) = FloatArray((seconds * rate).toInt()) { (level * sin(2 * PI * hz * it / rate)).toFloat() }
    private fun db(x: FloatArray, from: Int = x.size / 2) = 10 * log10((from until x.size).sumOf { x[it].toDouble() * x[it] } / (x.size - from) + 1e-12)
    private fun change(tone: Tone, hz: Double): Double {
        val x = sine(hz, 0.05)
        return db(x.copyOf().also { ToneFilter(rate).apply { this.tone = tone }.process(it) }) - db(x)
    }

    @Test fun korektorTrafiaWSwojePasma() {
        assertTrue(change(Tone(rumbleHz = 100), 40.0) < -28)
        assertEquals(0.0, change(Tone(rumbleHz = 100), 400.0), 0.3)
        assertEquals(-6.0, change(Tone(mud = -6), 300.0), 0.2)
        assertEquals(8.0, change(Tone(clarity = 8), 3000.0), 0.2)
        assertEquals(0.0, change(Tone(clarity = 8), 100.0), 0.3)
        assertEquals(6.0, change(Tone(air = 6), 15_000.0), 0.5)
        assertEquals(0.0, change(Tone(air = 6), 500.0), 0.3)
        assertEquals(0.0, change(Tone(), 1000.0), 0.001)
    }

    /** Cicha i głośna osoba mają wyjść podobnie, a szum w przerwach nie może urosnąć do poziomu mowy. */
    @Test fun wyrownujeGlosnosc() {
        val random = Random(1)
        fun talk(level: Double) = FloatArray(rate * 20) {
            val t = it.toDouble() / rate
            val speaking = t % 1.6 < 1.1
            ((if (speaking) level * sin(2 * PI * 220 * t) * (0.6 + 0.4 * sin(2 * PI * 4 * t)) else 0.0) + 0.0006 * random.nextDouble(-1.0, 1.0)).toFloat()
        }
        fun level(x: FloatArray, from: Double) = db(x.copyOfRange((from * rate).toInt(), ((from + 0.3) * rate).toInt()), 0)
        val quiet = talk(0.012).also { ToneFilter(rate).apply { tone = Tone(level = 100) }.process(it) }
        val loud = talk(0.6).also { ToneFilter(rate).apply { tone = Tone(level = 100) }.process(it) }
        val speech = 16 + 0.4
        assertTrue("różnica ${level(loud, speech) - level(quiet, speech)}", abs(level(loud, speech) - level(quiet, speech)) < 6)
        assertTrue(level(quiet, 16 + 1.25) < level(quiet, speech) - 15)
    }

    @Test fun ogranicznikNiePrzesterowuje() {
        val x = FloatArray(rate) { if (it % 7000 < 300) 0.95f * (if (it % 2 == 0) 1 else -1) else 0.1f }
        ToneFilter(rate).apply { tone = Tone(clarity = 12, air = 9, level = 100) }.process(x)
        assertTrue("szczyt ${x.maxOf { abs(it) }}", x.all { abs(it) <= 0.9f })
    }

    @Test fun kawalkiDajaToSamoCoCalosc() {
        val x = FloatArray(rate) { sin(it * 0.05).toFloat() * 0.3f }
        val whole = x.copyOf().also { ToneFilter(rate).apply { tone = TonePreset.WATCH.tone }.process(it) }
        val filter = ToneFilter(rate).apply { tone = TonePreset.WATCH.tone }
        val parts = x.toList().chunked(777).flatMap { it.toFloatArray().also(filter::process).toList() }.toFloatArray()
        assertArrayEquals(whole, parts, 0f)
    }

    /** Udaje model, który oddaje dźwięk ściszony do zera albo bez zmian, z opóźnieniem i nierównymi porcjami. */
    private class Delayed(private val gain: Float) : Denoiser {
        override val delay = 1920
        private var tail = FloatArray(delay)
        override fun run(samples: FloatArray): FloatArray {
            tail += FloatArray(samples.size) { samples[it] * gain }
            val n = (tail.size - delay).coerceAtLeast(0) / 480 * 480
            return tail.copyOf(n).also { tail = tail.copyOfRange(n, tail.size) }
        }
        override fun flush() = tail.also { tail = FloatArray(0) }
        override fun close() = Unit
    }

    @Test fun odszumianieNiePrzesuwaDzwieku() {
        val x = FloatArray(rate + 1234) { sin(it * it * 1e-6).toFloat() * 0.5f }
        fun run(gain: Float): FloatArray {
            val d = GentleDenoiser(Delayed(gain))
            return x.toList().chunked(1000).flatMap { d.process(it.toFloatArray()).toList() }.toFloatArray() + d.finish()
        }
        assertArrayEquals(x, run(1f), 1e-6f)
        assertArrayEquals(FloatArray(x.size) { x[it] * 0.355f }, run(0f), 1e-6f)
    }

    @Test fun ramkiMajaStalyRozmiarIDopelnionyKoniec() {
        val frames = mutableListOf<ShortArray>()
        val framer = Framer { frames += it.copyOf() }
        framer.add(FloatArray(700) { 0.5f })
        framer.add(FloatArray(500) { 0.5f })
        framer.finish()
        framer.finish()
        assertEquals(2, frames.size)
        assertEquals(1200, frames.sumOf { f -> f.count { it > 0 } })
        assertTrue(frames.all { it.size == OpusFileEncoder.FRAME })
    }

    @Test fun probkiKazdegoRodzajuDajaTenSamDzwiek() {
        fun mono(encoding: Int, channels: Int = 1, fill: ByteBuffer.() -> Unit) =
            ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply(fill).apply { flip() }.let { AudioDecoder.mono(it.slice().order(ByteOrder.LITTLE_ENDIAN), encoding, channels) }
        val expected = floatArrayOf(0.5f, -0.25f)
        assertArrayEquals(expected, mono(AudioFormat.ENCODING_PCM_16BIT) { putShort(16384).putShort(-8192) }, 0.01f)
        assertArrayEquals(expected, mono(AudioFormat.ENCODING_PCM_FLOAT) { putFloat(0.5f).putFloat(-0.25f) }, 0.01f)
        assertArrayEquals(expected, mono(AudioFormat.ENCODING_PCM_32BIT) { putInt(1 shl 30).putInt(-(1 shl 29)) }, 0.01f)
        assertArrayEquals(expected, mono(AudioFormat.ENCODING_PCM_24BIT_PACKED) { put(0).put(0).put(0x40).put(0).put(0).put(0xE0.toByte()) }, 0.01f)
        assertArrayEquals(expected, mono(AudioFormat.ENCODING_PCM_8BIT) { put(192.toByte()).put(96) }, 0.01f)
        assertArrayEquals("stereo", floatArrayOf(0.125f), mono(AudioFormat.ENCODING_PCM_16BIT, 2) { putShort(16384).putShort(-8192) }, 0.01f)
    }

    /** Próbki z ffmpeg: 440 Hz, 0,3 s. Stereo ma w prawym kanale ciszę, więc po zmieszaniu jest o połowę cichsze. */
    @Test fun wlasnyOdczytProstychFormatow() = runBlocking {
        val files = File("src/test/resources/formaty").listFiles()!!.sortedBy { it.name }
        assertEquals(12, files.size)
        for (f in files) {
            val audio = checkNotNull(PlainAudio.open(f)) { f.name }
            assertEquals(f.name, 300f, audio.durationMs.toFloat(), 65f)
            suspend fun read(startMs: Long) = ArrayList<FloatArray>().also { list -> audio.decode(48_000, startMs) { list += it } }.let { l ->
                FloatArray(l.sumOf { it.size }).also { out -> var at = 0; l.forEach { it.copyInto(out, at); at += it.size } }
            }
            val x = read(0)
            val mid = x.copyOfRange(2_400, 12_000)
            val level = if ("stereo" in f.name) 0.25 else 0.5
            assertEquals("${f.name}: głośność", level / sqrt(2.0), sqrt(mid.sumOf { it.toDouble() * it } / mid.size), 0.02)
            assertEquals("${f.name}: ton", 176f, mid.toList().zipWithNext().count { (a, b) -> a < 0 != b < 0 }.toFloat(), 2f)
            val later = read(100)
            for (i in 200 until 4_000) assertEquals("${f.name}: wznowienie", x[4_800 + i], later[i], 0.02f)
        }
    }

    @Test fun barwaPrzezywaZapis() {
        TonePreset.entries.forEach { assertEquals(it.tone, Tone.decode(it.tone.encode())) }
        assertNull(Tone.decode("zepsute"))
        assertNull(Tone.decode(null))
    }
}

package pl.jack4b.dyktafon

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.jack4b.dyktafon.work.isNewer
import pl.jack4b.dyktafon.ai.AudioWindow
import pl.jack4b.dyktafon.ai.SpeechChunk
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.ai.Summarizer
import pl.jack4b.dyktafon.ai.paragraphs
import pl.jack4b.dyktafon.ai.tokensToWords
import pl.jack4b.dyktafon.audio.OggOpusWriter
import pl.jack4b.dyktafon.audio.PeakCollector
import pl.jack4b.dyktafon.audio.Resampler
import pl.jack4b.dyktafon.audio.VoiceGate
import pl.jack4b.dyktafon.audio.opusPacketSamples
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.Segment
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.Slot
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.data.Window
import pl.jack4b.dyktafon.data.Word
import pl.jack4b.dyktafon.data.parts
import pl.jack4b.dyktafon.data.current
import pl.jack4b.dyktafon.data.edited
import pl.jack4b.dyktafon.data.fallsOn
import pl.jack4b.dyktafon.data.weekIndex
import pl.jack4b.dyktafon.ui.counter
import pl.jack4b.dyktafon.ui.estimate
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.screens.excerpt
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.work.Gate
import pl.jack4b.dyktafon.work.gate

class LogicTest {
    @get:Rule val tmp = TemporaryFolder()
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(warsaw)

    // --- plan

    @Test fun `okno nocne i przez polnoc`() {
        val night = Window(60, 360)
        assertFalse(night.isOpen(at("2026-12-23T00:59")))
        assertTrue(night.isOpen(at("2026-12-23T01:00")))
        assertFalse(night.isOpen(at("2026-12-23T06:00")))
        val late = Window(23 * 60, 5 * 60)
        assertTrue(late.isOpen(at("2026-12-23T23:30")))
        assertTrue(late.isOpen(at("2026-12-23T04:59")))
        assertFalse(late.isOpen(at("2026-12-23T12:00")))
        assertEquals(at("2026-12-24T01:00"), night.nextOpen(at("2026-12-23T20:00")))
        assertEquals(at("2026-12-23T01:00"), night.nextOpen(at("2026-12-23T00:10")))
    }

    @Test fun `zmiana czasu nie gubi okna`() {
        // 28 marca 2027 godzina 2:00-3:00 nie istnieje.
        val open = Window(150, 300).nextOpen(at("2027-03-27T20:00"))
        assertEquals(LocalDate.of(2027, 3, 28), open.toLocalDate())
        assertTrue(Window(150, 300).isOpen(open))
    }

    @Test fun `bramka pracy`() {
        val s = Settings(planEnabled = true)
        fun g(mode: JobMode = JobMode.WINDOW, set: Settings = s, rec: Boolean = false, charging: Boolean = true, hot: Boolean = false, over: Boolean = false, now: ZonedDateTime = at("2026-12-23T02:00")) =
            gate(mode, set, rec, charging, hot, over, now)
        assertEquals(Gate.GO, g())
        assertEquals(Gate.STOP, g(charging = false))
        assertEquals(Gate.GO, g(charging = false, set = s.copy(onlyCharging = false)))
        assertEquals(Gate.STOP, g(now = at("2026-12-23T12:00")))
        assertEquals(Gate.STOP, g(set = s.copy(planEnabled = false)))
        assertEquals(Gate.GO, g(mode = JobMode.NOW, now = at("2026-12-23T12:00"), charging = false))
        assertEquals(Gate.WAIT, g(rec = true))
        assertEquals(Gate.WAIT, g(hot = true))
        assertEquals(Gate.GO, g(hot = true, set = s.copy(pauseWhenHot = false)))
        assertEquals(Gate.WAIT, g(over = true, set = s.copy(pauseWhenHot = false)))
    }

    // --- stałe terminy

    @Test fun `termin co tydzien z zapasem przed poczatkiem`() {
        val slots = listOf(Slot(1, 1, 3, 600, 645), Slot(2, 2, 3, 645, 690))
        assertEquals(1L, slots.current(LocalDateTime.parse("2026-12-23T09:56"))?.id)
        assertNull(slots.current(LocalDateTime.parse("2026-12-23T09:50")))
        assertEquals("trwający ma pierwszeństwo przed następnym", 1L, slots.current(LocalDateTime.parse("2026-12-23T10:42"))?.id)
        assertEquals(2L, slots.current(LocalDateTime.parse("2026-12-23T10:45"))?.id)
        assertNull(slots.current(LocalDateTime.parse("2026-12-24T10:10")))
    }

    @Test fun `termin co dwa tygodnie przechodzi przez nowy rok`() {
        val day = LocalDate.of(2026, 12, 23)
        val slot = Slot(1, 1, 3, 0, 1, everyWeeks = 2, weekParity = Math.floorMod(weekIndex(day), 2L).toInt())
        assertEquals(listOf(true, false, true, false, true), (0L..4).map { slot.fallsOn(day.plusWeeks(it)) })
    }

    // --- dźwięk

    @Test fun `ogg ma poprawna dlugosc takze po ucieciu`() {
        val file = tmp.newFile("a.ogg")
        val packet = ByteArray(300) { it.toByte() }.also { it[0] = 0x78 } // CELT 20 ms
        assertEquals(960, opusPacketSamples(packet))
        OggOpusWriter(file).use { w -> repeat(500) { w.write(packet) } }
        assertEquals(10_000L, OggOpusWriter.durationMs(file))
        val cut = tmp.newFile("b.ogg").apply { writeBytes(file.readBytes().copyOf((file.length() * 0.55).toInt())) }
        assertTrue(OggOpusWriter.durationMs(cut) in 4_000L..6_000L)
        assertEquals(0L, OggOpusWriter.durationMs(tmp.newFile("c.ogg")))
    }

    @Test fun `ogg czyta ffprobe`() {
        // Prawdziwe pakiety Opus z pliku ffmpeg, przepisane naszym zapisem i sprawdzone niezależnym dekoderem.
        val ffmpeg = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)
        org.junit.Assume.assumeTrue(ffmpeg)
        val source = File(tmp.root, "src.ogg")
        run("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "sine=440:duration=5", "-c:a", "libopus", "-b:a", "24k", source.path)
        val ours = File(tmp.root, "ours.ogg")
        OggOpusWriter(ours).use { w -> packets(source.readBytes()).drop(2).forEach(w::write) }
        val report = run("ffmpeg", "-v", "warning", "-i", ours.path, "-f", "s16le", "-ar", "48000", File(tmp.root, "o.raw").path)
        assertEquals("", report.trim())
        assertEquals(5.0, File(tmp.root, "o.raw").length() / 2 / 48_000.0, 0.05)
    }

    private fun run(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        return p.inputStream.readBytes().decodeToString().also { assertEquals(it, 0, p.waitFor()) }
    }

    private fun packets(ogg: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var pending = ByteArray(0)
        var i = 0
        while (i < ogg.size) {
            val n = ogg[i + 26].toInt() and 0xFF
            var data = i + 27 + n
            for (s in 0 until n) {
                val size = ogg[i + 27 + s].toInt() and 0xFF
                pending += ogg.copyOfRange(data, data + size)
                data += size
                if (size < 255) { out += pending; pending = ByteArray(0) }
            }
            i = data
        }
        return out
    }

    @Test fun `resampler zachowuje ton i usuwa aliasing`() {
        fun tone(hz: Double) = FloatArray(48_000) { sin(2 * PI * hz * it / 48_000).toFloat() }
        fun resample(x: FloatArray): FloatArray {
            val r = Resampler(48_000, 16_000)
            return x.toList().chunked(777).map { r.process(it.toFloatArray()) }.fold(FloatArray(0)) { a, b -> a + b } + r.finish()
        }
        val out = resample(tone(1000.0))
        assertEquals(16_000f, out.size.toFloat(), 20f)
        for (i in 200 until 15_000) assertEquals(sin(2 * PI * 1000 * i / 16_000).toFloat(), out[i], 0.02f)
        val alias = resample(tone(12_000.0)).drop(200).take(15_000)
        assertTrue(sqrt(alias.sumOf { it.toDouble() * it } / alias.size) < 0.01)
    }

    @Test fun `resampler trafia w ton przy kazdej czestotliwosci zrodla`() {
        for (rate in listOf(8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 88_200, 96_000)) {
            val r = Resampler(rate, 48_000)
            val x = FloatArray(rate) { sin(2 * PI * 700 * it / rate).toFloat() }
            val out = x.toList().chunked(1000).map { r.process(it.toFloatArray()) }.fold(FloatArray(0)) { a, b -> a + b } + r.finish()
            assertEquals("$rate", 48_000f, out.size.toFloat(), 60f)
            for (i in 300 until 47_000) assertEquals("$rate, próbka $i", sin(2 * PI * 700 * i / 48_000).toFloat(), out[i], 0.02f)
        }
    }

    @Test fun `bramka ciszy zostawia mowe i poczatki slow`() {
        val gate = VoiceGate()
        fun quiet() = ShortArray(960) { if (it % 2 == 0) 8 else -8 }
        fun loud(tag: Int) = ShortArray(960) { if (it % 2 == 0) (8000 + tag).toShort() else (-8000).toShort() }
        val spoken = (0 until 100).sumOf { gate.push(loud(it)).size }
        assertEquals(100, spoken)
        val silent = (0 until 500).sumOf { gate.push(quiet()).size }
        assertTrue("cisza zostaje tylko na podtrzymanie: $silent", silent in 60..80)
        assertFalse(gate.open)
        assertEquals("bufor sprzed słowa", 16, gate.push(loud(0)).size)
        assertTrue(gate.skippedMs in 8_000L..8_600L)
    }

    @Test fun `obwiednia ma staly rozmiar`() {
        val p = PeakCollector()
        repeat(3000) { i -> p.add(ShortArray(960) { if (i in 1000..1100) 30000 else 100 }) }
        val r = p.result()
        assertEquals(160, r.size)
        assertTrue((r[55].toInt() and 0xFF) > 200 && (r[10].toInt() and 0xFF) < 30)
    }

    // --- teksty

    @Test fun `tokeny skladaja sie w slowa`() {
        val words = tokensToWords(listOf(" Dzień", " do", "bry", ",", " świe", "cie", "."), listOf(100, 500, 600, 700, 900, 1000, 1100), 1300)
        assertEquals(listOf("Dzień", "dobry,", "świecie."), words.map { it.text })
        assertEquals(listOf(100L, 500L, 900L), words.map { it.startMs })
        assertTrue(words.zipWithNext().all { (a, b) -> a.endMs <= b.startMs } && words.last().endMs <= 1500)
        assertTrue(tokensToWords(emptyList(), emptyList(), 0).isEmpty())
    }

    @Test fun `akapity koncza sie na zdaniu`() {
        val words = List(200) { Word(if (it % 10 == 9) "koniec." else "słowo", it * 300L, it * 300L + 250) }
        val out = paragraphs(words)
        assertEquals(200, out.sumOf { it.words.size })
        assertTrue(out.size > 2 && out.dropLast(1).all { it.text.endsWith(".") })
    }

    @Test fun `porcja mowy laczy bliskie wypowiedzi`() {
        val c = SpeechChunk()
        assertTrue(c.accepts(1000, 500))
        c.add(1000, 500)
        c.add(2000, 10)
        assertEquals(1000 to 2010, c.start to c.end)
        assertFalse("za długa przerwa", c.accepts(2010 + 32_001, 10))
        assertFalse("za długa całość", c.accepts(2100, 24 * 16_000))
        c.clear()
        assertTrue(c.accepts(1_000_000, 1))
    }

    @Test fun `okno dzwieku zawija sie bez przesuniecia`() {
        val w = AudioWindow(100)
        repeat(25) { k -> w.add(FloatArray(10) { (k * 10 + it).toFloat() }) }
        assertEquals((180..229).map { it.toFloat() }, w.copy(180, 230).toList())
        assertEquals("poza buforem tylko to, co jest", 100, w.copy(0, 999).size)
        assertEquals(150f, w.copy(0, 999)[0])
    }

    @Test fun `poprawka tekstu nie rusza czasow reszty`() {
        val seg = Segment(0, 4000, listOf("ala", "ma", "kota", "teraz").mapIndexed { i, w -> Word(w, i * 1000L, i * 1000L + 900) })
        val e = seg.edited("ala ma dużego psa teraz")
        assertEquals("ala ma dużego psa teraz", e.text)
        assertEquals(seg.words[1], e.words[1])
        assertEquals(seg.words[3], e.words[4])
        assertTrue(e.words.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        assertTrue(seg.edited("  ").words.isEmpty())
        assertEquals(seg.words, seg.edited(seg.text).words)
    }

    @Test fun `transkrypcja przechodzi przez zapis, takze wielogodzinna`() {
        val long = Transcript(segments = paragraphs(List(60_000) { Word("słowo${it % 900}", it * 400L, it * 400L + 300) }))
        val packed = long.encode()
        assertEquals(long, Transcript.decode(packed))
        assertTrue("6,5 h tekstu: ${packed.size} B", packed.size < 1_500_000)
        assertNull(Transcript.decode(byteArrayOf(1, 2, 3)))
    }

    @Test fun `streszczenie znosi balagan modelu`() {
        val s = SummaryText.parse("**TYTUŁ:** \"Fotosynteza\"\n\n## STRESZCZENIE: Pierwsze zdanie.\nDrugie.\nZADANIA:\n* Oddać referat do piątku\n- brak\n")
        assertEquals(SummaryText("Fotosynteza", "Pierwsze zdanie. Drugie.", listOf("Oddać referat do piątku")), s)
        assertEquals(s, SummaryText.parse(s.encode()))
        assertEquals("Sam tekst.", SummaryText.parse("Sam tekst.").body)
        assertTrue(SummaryText.parse("TYTUŁ: a\nSTRESZCZENIE: b\nZADANIA: brak").tasks.isEmpty())
    }

    @Test fun `podzial dlugiego tekstu niczego nie gubi`() {
        val text = "To jest zdanie numer jeden. ".repeat(1000).trim()
        val parts = SummaryText.split(text)
        assertTrue(parts.all { it.length <= 7000 && it.endsWith(".") })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test fun `proba GPU lapie przeklamane liczby`() {
        assertTrue(Summarizer.sampleIntact("Faktura 4817 z 27 marca, kwota 1362 zł, telefon 605 938 214, sala 306, godzina 9:45."))
        assertFalse(Summarizer.sampleIntact("Faktura 4877 z 27 marca, kwota 1362 zł, telefon 605 938 214, sala 306, godzina 9:45."))
        assertFalse(Summarizer.sampleIntact(""))
    }

    @Test fun `napisy po polsku`() {
        assertEquals(listOf("0 nagrań", "1 nagranie", "2 nagrania", "5 nagrań", "12 nagrań", "22 nagrania", "112 nagrań"), listOf(0, 1, 2, 5, 12, 22, 112).map(::recordings))
        assertEquals("1:02:03", counter(3_723_000))
        assertEquals("04:07", counter(247_000))
        assertEquals("672 MB", size(671_607_391))
        assertEquals("ok. 6 min", estimate(3_600_000, 10f))
        assertNull(estimate(1000, 0f))
        assertEquals("…bardzo ważne Światło tu", excerpt("x".repeat(60) + " bardzo ważne Światło tu", "światło"))
        assertNull(excerpt("abc", "z"))
        assertArrayEquals(byteArrayOf(), PeakCollector().result())
        assertEquals(0, abs(0))
    }

    @Test fun `numery wersji porownuje liczbami`() {
        assertTrue(isNewer("2.10.0", "2.9.3"))
        assertTrue(isNewer("2.2.1", "2.2"))
        assertFalse(isNewer("2.2.0", "2.2"))
        assertFalse(isNewer("2.1.9", "2.2.0"))
    }

    @Test fun spisTresci() {
        fun talk(minutes: Int) = pl.jack4b.dyktafon.ai.paragraphs((0 until minutes * 120).map { Word(if (it % 12 == 11) "koniec." else "słowo", it * 500L, it * 500L + 400) })
        assertEquals("krótkie bez podziału", 1, talk(9).parts().size)
        assertEquals(emptyList<IntRange>(), emptyList<pl.jack4b.dyktafon.data.Segment>().parts())
        val long = talk(90)
        val parts = long.parts()
        assertEquals(18, parts.size)
        assertEquals("każdy akapit dokładnie raz", long.indices.toList(), parts.flatten())
        parts.forEachIndexed { i, p -> assertEquals(i.toLong(), long[p.first].startMs / 300_000) }
        // Długa cisza w środku nie tworzy pustych części.
        val gap = long.filter { it.startMs !in 600_000..2_400_000 }
        assertEquals(gap.indices.toList(), gap.parts().flatten())
        assertTrue(gap.parts().none { it.isEmpty() })
    }

    /** Aplikacja musi oczekiwać dokładnie tych plików, które robi przepis z katalogu model. */
    @Test fun sumyPolskiegoModelu() {
        val recipe = java.io.File("../model/SHA256SUMS").readLines().associate { it.substringAfter("  ") to it.substringBefore(" ") }
        assertEquals(recipe, pl.jack4b.dyktafon.ai.ModelSpec.POLISH.files.associate { it.name to it.sha256 })
    }
}

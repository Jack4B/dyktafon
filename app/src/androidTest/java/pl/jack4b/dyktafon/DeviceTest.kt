package pl.jack4b.dyktafon

import android.Manifest
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.audio.AudioDecoder
import pl.jack4b.dyktafon.audio.OggOpusWriter
import pl.jack4b.dyktafon.audio.OpusFileEncoder
import pl.jack4b.dyktafon.audio.RecorderService
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Transcript

/** Sprawdza to, czego nie da się na komputerze: kodeki, mikrofon, usługi i biblioteki natywne. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val app = ApplicationProvider.getApplicationContext<DyktafonApp>()
    private val graph = app.graph

    @Test fun kodekZapisujeICzyta() = runBlocking {
        val file = File(app.cacheDir, "ton.ogg")
        val seconds = 5
        OpusFileEncoder(file, 24_000).use { enc ->
            for (f in 0 until seconds * 50) {
                enc.encode(ShortArray(OpusFileEncoder.FRAME) { (12_000 * sin(2 * PI * 440 * (f * OpusFileEncoder.FRAME + it) / 48_000)).toInt().toShort() })
            }
        }
        assertEquals(seconds * 1000f, OggOpusWriter.durationMs(file).toFloat(), 60f)
        assertTrue("rozmiar ${file.length()}", file.length() in 6_000L..30_000L)

        var pcm = FloatArray(0)
        AudioDecoder.decode(file, 16_000) { pcm += it }
        assertEquals(seconds * 16_000f, pcm.size.toFloat(), 1_600f)
        val mid = pcm.copyOfRange(16_000, 48_000)
        assertEquals(12_000 / 32_768.0 / sqrt(2.0), sqrt(mid.sumOf { it.toDouble() * it } / mid.size), 0.05)
        assertEquals("440 Hz", 1760f, mid.toList().zipWithNext().count { (a, b) -> a < 0 != b < 0 }.toFloat(), 12f)

        var tail = 0
        AudioDecoder.decode(file, 16_000, 3_000) { tail += it.size }
        assertEquals("wznowienie od 3 s", 32_000f, tail.toFloat(), 2_400f)
    }

    @Test fun nagranieTrafiaDoBiblioteki() = runBlocking {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.RESUMED)
            val cassette = graph.library.createCassette("Próba", 1, null)
            withContext(Dispatchers.Main) {
                graph.recorder.start(RecordTarget(cassetteId = cassette, cassetteTitle = "Próba"))
                RecorderService.launch(app)
            }
            withTimeout(120_000) { graph.recorder.state.first { it.elapsedMs > 3_000 } }
            graph.recorder.mark()
            graph.recorder.stop()
            val memo = withTimeout(30_000) { graph.library.dao.memosIn(cassette).first { it.isNotEmpty() } }.single()
            Log.i("DeviceTest", "nagranie ${memo.durationMs} ms, ${memo.sizeBytes} B, ${memo.title}")
            assertTrue(memo.durationMs >= 3_000 && memo.marks.size == 1 && memo.peaks.isNotEmpty())
            assertTrue(graph.library.audioFile(memo).exists())
            assertTrue("nic nie rusza samo", graph.library.dao.queue().first().isEmpty())

            withContext(Dispatchers.Main) { graph.player.play(listOf(memo), memo.id) }
            withTimeout(60_000) { graph.player.state.first { it.memoId == memo.id && it.positionMs > 300 } }
            withContext(Dispatchers.Main) { graph.player.stop() }
        }
    }

    /** Wymaga modelu mowy i pliku mowa.ogg w pamięci aplikacji; bez nich jest pomijany. */
    @Test fun transkrypcjaPrzezKolejke(): Unit = runBlocking {
        val sample = File(app.filesDir, "mowa.ogg")
        assumeTrue(sample.exists() && graph.models.isReady(ModelSpec.SPEECH))
        val stored = File(graph.library.audioDir, "mowa.ogg").also { sample.copyTo(it, overwrite = true) }
        val memo = Memo("mowa", null, "Mowa", 0, OggOpusWriter.durationMs(stored), stored.name, stored.length())
        graph.library.dao.eraseMemos(listOf(memo.id))
        graph.library.dao.insert(memo)
        ActivityScenario.launch(MainActivity::class.java).use {
            graph.processing.request(listOf(memo.id), JobType.TRANSCRIBE, JobMode.NOW)
            val started = System.nanoTime()
            withTimeout(1_500_000) {
                while (graph.library.dao.memo(memo.id)!!.transcript == null) {
                    graph.library.dao.queue().first().firstOrNull()?.job?.error?.let { error(it) }
                    delay(500)
                }
            }
            val t = Transcript.decode(graph.library.dao.memo(memo.id)!!.transcript)!!
            Log.i("DeviceTest", "${memo.durationMs} ms dźwięku w ${(System.nanoTime() - started) / 1_000_000} ms: ${t.plainText}")
            val words = t.segments.flatMap { it.words }
            assertTrue(words.size > 4)
            assertTrue(words.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
            assertTrue(abs(words.last().endMs - memo.durationMs) < 5_000)
        }
    }
}

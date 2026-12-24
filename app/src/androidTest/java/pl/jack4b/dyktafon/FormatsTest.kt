package pl.jack4b.dyktafon

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.jack4b.dyktafon.data.Quality
import pl.jack4b.dyktafon.work.CompactWorker

/** Wczytuje po kolei wszystko z katalogu „formaty” w pamięci aplikacji (pliki po 3 s). Bez niego test jest pomijany. */
@RunWith(AndroidJUnit4::class)
class FormatsTest {
    private val app = ApplicationProvider.getApplicationContext<DyktafonApp>()
    private val graph = app.graph

    @Test fun kazdyPlikWchodziAlboKonczySieBledem() = runBlocking {
        val dir = File(app.filesDir, "formaty")
        assumeTrue(dir.isDirectory)
        // Typowe dla zegarków i starszych telefonów, a na komputerze rzadko jest koder.
        amr(File(dir, "amr-nb.amr"), MediaFormat.MIMETYPE_AUDIO_AMR_NB, 8_000, 12_200, "#!AMR\n")
        amr(File(dir, "amr-wb.awb"), MediaFormat.MIMETYPE_AUDIO_AMR_WB, 16_000, 23_850, "#!AMR-WB\n")
        val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
        assumeTrue(files.isNotEmpty())
        val wrong = ArrayList<String>()
        for (f in files) {
            val t0 = System.nanoTime()
            fun ms(from: Long) = (System.nanoTime() - from) / 1_000_000
            val memo = runCatching { graph.importer.import(Uri.fromFile(f), f.name, f.name, null) }
                .getOrElse { Log.i(TAG, "${f.name}: BŁĄD po ${ms(t0)} ms, ${it.message}"); null } ?: continue
            val copied = ms(t0)
            val t1 = System.nanoTime()
            graph.importer.compact(memo.id, Quality.entries.first())
            val done = graph.library.dao.memo(memo.id)!!
            val peak = done.peaks.maxOf { it.toInt() and 0xFF }
            Log.i(TAG, "${f.name}: kopia $copied ms, zmniejszenie ${ms(t1)} ms, ${memo.durationMs} -> ${done.durationMs} ms, ${memo.sizeBytes} -> ${done.sizeBytes} B, ${done.fileName.substringAfterLast('.')}, szczyt $peak")
            if (!graph.library.audioFile(done).exists() || done.peaks.isEmpty()) wrong += f.name
            if (!f.name.startsWith("uciety") && (abs(done.durationMs - 3_000) > 300 || peak !in 40..255)) wrong += f.name
            graph.library.eraseMemos(listOf(done))
        }
        assertTrue("źle: $wrong", wrong.isEmpty())
    }

    /** Prawdziwa kolejka systemu: kopie są od razu, a po chwili same maleją. */
    @Test fun zmniejszanieIdzieWTle() = runBlocking {
        val sources = File(app.filesDir, "formaty").listFiles { f -> f.name.startsWith("wav16") || f.name.startsWith("aac44") }.orEmpty()
        assumeTrue(sources.isNotEmpty())
        val memos = sources.map { graph.importer.import(Uri.fromFile(it), it.name, it.name, null) }
        assertTrue(memos.all { graph.library.audioFile(it).length() == it.sizeBytes && it.peaks.isEmpty() })
        CompactWorker.start(app)
        withTimeout(240_000) { while (graph.library.dao.uncompacted().isNotEmpty()) delay(500) }
        val done = graph.library.dao.memos(memos.map { it.id })
        done.forEach { Log.i(TAG, "w tle: ${it.title}, ${it.sizeBytes} B, ${it.fileName.substringAfterLast('.')}") }
        assertTrue(done.all { it.fileName.endsWith(".ogg") && graph.library.audioFile(it).length() == it.sizeBytes && it.peaks.size > 10 })
        assertTrue("oryginały zostają", sources.all { it.exists() })
        graph.library.eraseMemos(done)
    }

    private fun amr(file: File, mime: String, rate: Int, bitrate: Int, magic: String) {
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(MediaFormat.createAudioFormat(mime, rate, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, bitrate) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val frame = rate / 50
        var sent = 0
        file.outputStream().use { out ->
            out.write(magic.toByteArray())
            while (true) {
                if (sent <= FRAMES) codec.dequeueInputBuffer(5_000).takeIf { it >= 0 }?.let { i ->
                    if (sent == FRAMES) codec.queueInputBuffer(i, 0, 0, sent * 20_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM) else {
                        val b = codec.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                        for (k in 0 until frame) b.putShort((9000 * sin(2 * PI * 440 * (sent * frame + k) / rate)).toInt().toShort())
                        codec.queueInputBuffer(i, 0, frame * 2, sent * 20_000L, 0)
                    }
                    sent++
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    out.write(ByteArray(info.size).also { codec.getOutputBuffer(o)!!.apply { position(info.offset) }.get(it) })
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.release()
    }

    private companion object {
        const val TAG = "Formaty"
        const val FRAMES = 150 // 3 s
    }
}

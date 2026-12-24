package pl.jack4b.dyktafon.audio

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.Quality

/**
 * Wczytuje obcy plik (WAV, MP3, M4A…) w dwóch krokach. Najpierw [import] kopiuje go bez zmian, więc nagranie jest
 * w bibliotece od razu. Potem, już w tle, [compact] zamienia kopię na mały Opus i rysuje falę.
 */
class AudioImporter(private val context: Context, private val library: Library) {
    suspend fun import(
        uri: Uri, fileName: String, title: String, cassetteId: Long?,
        id: String = UUID.randomUUID().toString(), follow: Boolean = true,
        createdAt: (durationMs: Long) -> Long = { System.currentTimeMillis() },
    ): Memo = withContext(Dispatchers.IO) {
        val target = File(library.audioDir, "$id.${extension(fileName)}")
        val temp = File(library.audioDir, "$id-in${Improver.TEMP}")
        try {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("Nie da się otworzyć pliku")).use { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 18)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            }
            check(temp)
            val duration = AudioDecoder.durationMs(temp)
            if (!temp.renameTo(target)) throw IOException("Nie da się zapisać pliku")
            Memo(
                id = id, cassetteId = cassetteId, title = title, createdAt = createdAt(duration),
                durationMs = duration, fileName = target.name, sizeBytes = target.length(),
            ).also { library.addMemo(it, follow) }
        } finally {
            temp.delete()
        }
    }

    /** Dekoduje sam początek: lepiej od razu powiedzieć, że telefon nie czyta formatu, niż dodać niemy wpis. */
    private suspend fun check(file: File) {
        try {
            AudioDecoder.decode(file, OpusFileEncoder.SAMPLE_RATE) { if (it.isNotEmpty()) throw Heard() }
        } catch (_: Heard) {
            return
        }
        throw IOException("Plik nie zawiera dźwięku")
    }

    private class Heard : Exception()

    /** [idle] wstrzymuje pracę, na przykład na czas nagrywania. Zwraca nagranie, jeśli zmienił się jego plik. */
    suspend fun compact(id: String, quality: Quality, idle: suspend () -> Unit = {}): Memo? = withContext(Dispatchers.Default) {
        val memo = library.dao.memo(id) ?: return@withContext null
        val source = library.audioFile(memo)
        // Nasz własny Opus bez fali, na przykład z kopii zapasowej. Drugi raz go nie kodujemy.
        val ready = memo.fileName == "$id.ogg"
        val peaks = PeakCollector()
        val temp = File(library.audioDir, "$id-small${Improver.TEMP}")
        var encoder: OpusFileEncoder? = null
        try {
            var samples = 0L
            encoder = if (ready) null else OpusFileEncoder(temp, quality.bitrate, durable = false)
            val framer = Framer {
                encoder?.encode(it)
                peaks.add(it)
            }
            AudioDecoder.decode(source, OpusFileEncoder.SAMPLE_RATE) {
                idle()
                samples += it.size
                framer.add(it)
            }
            framer.finish()
            encoder?.close()
            val duration = samples / 48
            val smaller = encoder != null && temp.length() in 1 until source.length()
            // Podmiany nie wolno przerwać w połowie: baza musi wskazywać plik, który istnieje.
            withContext(NonCancellable) {
                library.compacted(memo, temp.takeIf { smaller }, duration, peaks.result().takeIf { it.isNotEmpty() } ?: NO_PEAKS)
            }.takeIf { smaller }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Kopia zostaje taka, jaka była. Ponawianie przy każdym otwarciu aplikacji nic by nie dało.
            library.compacted(memo, null, memo.durationMs, NO_PEAKS)
            null
        } finally {
            runCatching { encoder?.close() }
            temp.delete()
        }
    }

    private fun extension(fileName: String) = when (val e = fileName.substringAfterLast('.', "").lowercase()) {
        "ogg" -> "oga" // „.ogg” jest zarezerwowane dla nagrań już zmniejszonych
        else -> e.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "bin"
    }

    private companion object {
        val NO_PEAKS = byteArrayOf(0)
    }
}

package pl.jack4b.dyktafon.audio

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.Quality

/** Wczytuje obcy plik (WAV, MP3, M4A…) i zapisuje go jako mały Opus. */
class AudioImporter(private val context: Context, private val library: Library) {
    suspend fun import(
        uri: Uri, name: String, cassetteId: Long?, quality: Quality,
        id: String = UUID.randomUUID().toString(), follow: Boolean = true,
        createdAt: (durationMs: Long) -> Long = { System.currentTimeMillis() },
    ): Memo =
        withContext(Dispatchers.Default) {
            val target = File(library.audioDir, "$id.ogg")
            val peaks = PeakCollector()
            val encoder = OpusFileEncoder(target, quality.bitrate)
            try {
                val framer = Framer {
                    encoder.encode(it)
                    peaks.add(it)
                }
                AudioDecoder.decode(context, uri, OpusFileEncoder.SAMPLE_RATE, framer::add)
                encoder.close()
                if (target.length() == 0L) throw IOException("Plik nie zawiera dźwięku")
            } catch (e: Throwable) {
                runCatching { encoder.close() }
                target.delete()
                throw e
            }
            Memo(
                id = id, cassetteId = cassetteId, title = name, createdAt = createdAt(encoder.durationMs),
                durationMs = encoder.durationMs, fileName = target.name, sizeBytes = target.length(),
                peaks = peaks.result(),
            ).also { library.addMemo(it, follow) }
        }
}

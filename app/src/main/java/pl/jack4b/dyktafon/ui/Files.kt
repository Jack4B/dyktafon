package pl.jack4b.dyktafon.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.Graph
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.work.CompactWorker

suspend fun importAudio(context: Context, graph: Graph, uris: List<Uri>, cassetteId: Long?) {
    var ok = 0
    toast(context, "Wczytuję…")
    for (uri in uris) {
        val name = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
        } ?: "Wczytane nagranie"
        runCatching {
            graph.importer.import(uri, name, name.substringBeforeLast('.'), cassetteId)
        }.onSuccess { ok++ }
    }
    if (ok > 0) CompactWorker.start(context)
    toast(context, if (ok == uris.size) "Wczytano: ${recordings(ok)}" else "Wczytano $ok z ${uris.size}. Reszty nie da się odczytać.")
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun transcriptText(title: String, memos: List<Memo>) = buildString {
    append("# ").append(title).append("\n")
    for (m in memos) {
        append("\n## ").append(m.title).append(" (").append(date(m.createdAt)).append(", ").append(duration(m.durationMs)).append(")\n\n")
        m.summary?.let { raw ->
            val s = SummaryText.parse(raw)
            append("> ").append(s.body).append("\n")
            s.tasks.forEach { append("> - ").append(it).append("\n") }
            append("\n")
        }
        append(Transcript.decode(m.transcript)?.plainText?.ifEmpty { "(brak mowy)" } ?: "(bez transkrypcji)").append("\n")
    }
}

private fun safe(name: String) = name.replace(Regex("[/\\\\:*?\"<>|]"), " ").trim().take(80).ifEmpty { "nagranie" }

private fun share(context: Context, files: List<File>, mime: String) {
    val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    context.startActivity(Intent.createChooser(intent.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

private fun freshShareDir(context: Context) = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }

/** Wysyła to, co słychać. [original] pomija odszumianie i korektor. */
suspend fun shareAudio(context: Context, graph: Graph, memos: List<Memo>, original: Boolean = false) {
    if (!original && memos.any { it.improved }) toast(context, "Przygotowuję poprawiony dźwięk…")
    val files = withContext(Dispatchers.IO) {
        val dir = freshShareDir(context)
        memos.mapIndexedNotNull { i, m ->
            val source = graph.library.audioFile(m)
            if (!source.exists()) return@mapIndexedNotNull null
            val base = safe(m.title)
            val type = if (original || !m.improved) source.extension else "ogg"
            val target = File(dir, "$base.$type").let { if (it.exists()) File(dir, "$base ${i + 1}.$type") else it }
            when {
                original || !m.improved -> source.copyTo(target)
                m.sound?.isFlat != false -> graph.library.playedFile(m).copyTo(target)
                else -> runCatching { graph.improver.render(m, target) }.onFailure { e ->
                    if (e is CancellationException) throw e
                    source.copyTo(target)
                }
            }
            target
        }
    }
    if (files.isNotEmpty()) share(context, files, if (files.all { it.extension == "ogg" }) "audio/ogg" else "audio/*")
}

suspend fun shareTranscripts(context: Context, title: String, memos: List<Memo>) {
    val file = withContext(Dispatchers.IO) {
        File(freshShareDir(context), "${safe(title)}.md").apply { writeText(transcriptText(title, memos)) }
    }
    share(context, listOf(file), "text/markdown")
}

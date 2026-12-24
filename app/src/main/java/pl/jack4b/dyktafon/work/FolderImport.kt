package pl.jack4b.dyktafon.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.MainActivity
import pl.jack4b.dyktafon.Notifications
import pl.jack4b.dyktafon.R
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.SourceFile
import pl.jack4b.dyktafon.data.SourceFolder
import pl.jack4b.dyktafon.graph

/** Plik dźwiękowy znaleziony w folderze innej aplikacji. */
data class SourceAudio(val uri: Uri, val name: String, val size: Long, val modified: Long) {
    /** Zawsze ten sam dla tego samego pliku, więc nagranie nie wczyta się dwa razy, nawet z dwóch folderów albo po przerwaniu. */
    val memoId: String = UUID.nameUUIDFromBytes("$name|$size|$modified".toByteArray()).toString()
    val title get() = name.substringBeforeLast('.').trim().ifEmpty { "Wczytane nagranie" }
}

data class FolderStatus(val found: Int = 0, val fresh: List<SourceAudio> = emptyList(), val failed: List<SourceAudio> = emptyList(), val lost: Boolean = false)

data class ImportState(
    val folders: Map<Long, FolderStatus> = emptyMap(),
    /** Folder, który właśnie się wczytuje. */
    val running: Long? = null,
    val done: Int = 0,
    val total: Int = 0,
    val message: String? = null,
)

/**
 * Nagrania z folderów innych aplikacji. Do biblioteki trafia skompresowana kopia, oryginał zostaje nietknięty.
 * Transkrypcja nigdy nie rusza od samego wczytania.
 */
class FolderImport(
    private val context: Context,
    private val library: Library,
    private val scope: CoroutineScope,
    private val recording: () -> Boolean,
    private val convert: suspend (audio: SourceAudio, cassetteId: Long) -> Unit,
) {
    private val dao = library.dao
    private val _state = MutableStateFlow(ImportState())
    val state = _state.asStateFlow()
    private var checking: Job? = null

    /** Zapamiętuje dostęp do folderu. Ten sam folder dodany drugi raz daje ten sam wpis. */
    suspend fun add(tree: Uri): Long {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val uri = tree.toString()
        val id = dao.sourceFolders().first().firstOrNull { it.uri == uri }?.id
            ?: dao.insert(SourceFolder(uri = uri, name = withContext(Dispatchers.IO) { folderName(tree) }))
        refresh(id)
        return id
    }

    /** Odłącza folder. Wczytane nagrania zostają. */
    suspend fun remove(folder: SourceFolder) {
        if (_state.value.running == folder.id) cancel()
        dao.deleteSourceFolder(folder.id)
        _state.update { it.copy(folders = it.folders - folder.id) }
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(folder.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    suspend fun refreshAll() = dao.sourceFolders().first().forEach { refresh(it.id) }

    suspend fun refresh(id: Long): FolderStatus {
        val folder = dao.sourceFolder(id) ?: return FolderStatus()
        val status = try {
            val files = withContext(Dispatchers.IO) { scan(Uri.parse(folder.uri)) }
            val seen = dao.sourceFiles().associate { it.memoId to it.failed }
            val present = dao.memoIds().toSet()
            FolderStatus(
                files.size,
                files.filter { it.memoId !in seen && it.memoId !in present },
                files.filter { seen[it.memoId] == true && it.memoId !in present },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cofnięte uprawnienie, usunięty folder albo wyjęta karta.
            FolderStatus(lost = true)
        }
        _state.update { it.copy(folders = it.folders + (id to status)) }
        return status
    }

    /** Po wejściu do biblioteki: zagląda tylko do folderów z włączonym samodzielnym wczytywaniem. */
    fun checkQuietly() {
        if (checking?.isActive == true || _state.value.running != null) return
        checking = scope.launch {
            val folder = dao.sourceFolders().first().filter { it.auto }.firstOrNull { settled(refresh(it.id).fresh).isNotEmpty() }
            if (folder != null) ImportWorker.start(context, null)
        }
    }

    fun start(id: Long) {
        val status = _state.value.folders[id] ?: return
        _state.update { it.copy(running = id, done = 0, total = status.fresh.size + status.failed.size, message = null) }
        ImportWorker.start(context, id)
    }

    fun cancel() {
        ImportWorker.cancel(context)
        _state.update { it.copy(running = null) }
    }

    /** [only] = null: wszystkie foldery z samodzielnym wczytywaniem. */
    internal suspend fun run(only: Long?, onProgress: suspend (done: Int, total: Int) -> Unit) {
        val ids = if (only != null) listOf(only) else dao.sourceFolders().first().filter { it.auto }.map { it.id }
        try {
            for (id in ids) importFolder(id, manual = only != null, onProgress)
        } finally {
            _state.update { it.copy(running = null) }
        }
    }

    private suspend fun importFolder(id: Long, manual: Boolean, onProgress: suspend (Int, Int) -> Unit) {
        val status = refresh(id)
        val files = (if (manual) status.fresh + status.failed else settled(status.fresh)).sortedBy { it.modified }
        if (files.isEmpty()) return
        _state.update { it.copy(running = id, done = 0, total = files.size, message = null) }
        var ok = 0
        for ((i, file) in files.withIndex()) {
            onProgress(i, files.size)
            // Nagrywanie ma pierwszeństwo przed kompresją cudzych plików.
            while (recording()) delay(2_000)
            // Folder można odłączyć w trakcie.
            val folder = dao.sourceFolder(id) ?: return
            if (library.audioDir.usableSpace < MIN_FREE) {
                _state.update { it.copy(message = "Za mało miejsca w telefonie. Wczytano: $ok z ${files.size}") }
                break
            }
            val failed = try {
                convert(file, target(folder))
                ok++
                false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                true
            }
            dao.insert(SourceFile(id, file.memoId, failed))
            _state.update { it.copy(done = i + 1) }
        }
        refresh(id)
    }

    /** Kaseta folderu. Powstaje dopiero z pierwszym nagraniem, a wyrzuconą zastępuje nowa. */
    private suspend fun target(folder: SourceFolder): Long {
        folder.cassetteId?.let { dao.cassette(it) }?.takeIf { it.deletedAt == null }?.let { return it.id }
        val id = library.createCassette(folder.name, folder.name.hashCode() and 0xFF, null)
        dao.setSourceCassette(folder.id, id)
        return id
    }

    /** Plik zmieniony przed chwilą może się jeszcze nagrywać w innej aplikacji. */
    private fun settled(files: List<SourceAudio>) = files.filter { System.currentTimeMillis() - it.modified > 60_000 }

    private fun folderName(tree: Uri): String = runCatching {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Folder"

    /** Folder razem z podfolderami, bo część aplikacji dzieli nagrania na tygodnie albo rodzaje. */
    private fun scan(tree: Uri): List<SourceAudio> {
        val files = ArrayList<SourceAudio>()
        val waiting = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val visited = HashSet<String>()
        while (waiting.isNotEmpty()) {
            val dir = waiting.removeFirst()
            if (!visited.add(dir)) continue
            val cursor = checkNotNull(
                context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir), COLUMNS, null, null, null),
            ) { "Brak odpowiedzi folderu" }
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1).orEmpty()
                    val mime = c.getString(2).orEmpty()
                    if (name.startsWith(".")) continue
                    if (mime == Document.MIME_TYPE_DIR) {
                        waiting += id
                    } else if (isAudio(name, mime) && c.getLong(3) > 0) {
                        files += SourceAudio(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, c.getLong(3), c.getLong(4))
                    }
                }
            }
        }
        // Ta sama kopia w dwóch podfolderach liczy się raz.
        return files.distinctBy { it.memoId }
    }

    private companion object {
        const val MIN_FREE = 200_000_000L
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    }
}

private val AUDIO = setOf("3ga", "3gp", "3gpp", "aac", "amr", "awb", "flac", "m4a", "m4b", "mp3", "oga", "ogg", "opus", "wav")
private val NOT_SOUND = setOf("audio/x-mpegurl", "audio/mpegurl", "audio/x-scpls", "audio/midi", "audio/x-midi")

/** Dyktafony zapisują 3GP jako „wideo”, a OGG jako „application”, więc liczy się też rozszerzenie. */
internal fun isAudio(name: String, mime: String) =
    name.substringAfterLast('.', "").lowercase() in AUDIO || (mime.startsWith("audio/") && mime !in NOT_SOUND)

private val DATE = Regex("""(?<!\d)(20\d\d)[-_. ]?(\d\d)[-_. ]?(\d\d)(?:[-_. T]{0,3}(\d\d)[-_.: ]?(\d\d)(?:[-_.: ]?(\d\d))?)?(?!\d)""")

/**
 * Kiedy powstało nagranie. Najpewniejsza jest data z nazwy, bo kopiowanie plików zmienia datę modyfikacji.
 * Ta druga wskazuje koniec nagrania, stąd odjęcie jego długości.
 */
internal fun recordedAt(name: String, modified: Long, durationMs: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
    val fromFile = if (modified in 1..now) modified - durationMs else now - durationMs
    val m = DATE.find(name) ?: return fromFile
    val (year, month, day, hour, minute, second) = m.destructured
    val named = runCatching {
        LocalDateTime.of(year.toInt(), month.toInt(), day.toInt(), hour.ifEmpty { "12" }.toInt(), minute.ifEmpty { "0" }.toInt(), second.ifEmpty { "0" }.toInt())
    }.getOrNull() ?: return fromFile
    if (hour.isEmpty() && Instant.ofEpochMilli(fromFile).atZone(zone).toLocalDate() == named.toLocalDate()) return fromFile
    return named.atZone(zone).toInstant().toEpochMilli().takeIf { it <= now } ?: fromFile
}

/** Długie wczytywanie z powiadomieniem. Przerwane rusza dalej od pierwszego brakującego pliku. */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo() = info(0, 0)

    private fun info(done: Int, total: Int) = ForegroundInfo(
        Notifications.IMPORT_ID,
        NotificationCompat.Builder(applicationContext, Notifications.PROCESSING)
            .setSmallIcon(R.drawable.ic_stat_tape)
            .setContentTitle("Wczytuję nagrania")
            .setContentText(if (total > 0) "${done + 1} z $total" else null)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(
                PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build(),
        if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    private suspend fun show(done: Int, total: Int) {
        runCatching { setForeground(info(done, total)) }.onFailure { if (it is CancellationException) throw it }
    }

    override suspend fun doWork(): Result {
        applicationContext.graph.folders.run(inputData.getLong(FOLDER, 0).takeIf { it != 0L }, ::show)
        return Result.success()
    }

    companion object {
        private const val FOLDER = "folder"
        private const val NAME = "import"

        fun start(context: Context, folder: Long?) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, if (folder != null) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ImportWorker>().setInputData(workDataOf(FOLDER to (folder ?: 0L))).build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}

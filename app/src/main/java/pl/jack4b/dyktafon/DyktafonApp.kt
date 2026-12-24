package pl.jack4b.dyktafon

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ai.ModelStore
import pl.jack4b.dyktafon.audio.AudioImporter
import pl.jack4b.dyktafon.audio.Improver
import pl.jack4b.dyktafon.audio.Recorder
import pl.jack4b.dyktafon.audio.TapePlayer
import pl.jack4b.dyktafon.data.Backup
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.LlmBackend
import pl.jack4b.dyktafon.data.SettingsStore
import pl.jack4b.dyktafon.data.TapeDatabase
import pl.jack4b.dyktafon.work.FolderImport
import pl.jack4b.dyktafon.work.Processing
import pl.jack4b.dyktafon.work.Updater
import pl.jack4b.dyktafon.work.recordedAt

/** Ręcznie złożone zależności: jedna aplikacja, jeden moduł, nie potrzeba do tego frameworka. */
class Graph(context: Context) {
    /** Wczytywanie wznowione przez system rusza razem z aplikacją. Jego świeże pliki to nie resztki. */
    private val startedAt = System.currentTimeMillis()

    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> android.util.Log.e("Dyktafon", "Błąd w tle", e) },
    )
    val settings = SettingsStore(context)
    val library = Library(
        Room.databaseBuilder(context, TapeDatabase::class.java, "tapes.db").build(),
        settings,
        File(context.filesDir, "audio").apply { mkdirs() },
    )
    val models = ModelStore(File(context.filesDir, "models"))
    val processing = Processing(context, library.dao, settings, models)
    val recorder = Recorder(context, library, settings, scope) { memo ->
        if (library.wantsAutoQueue(memo.cassetteId)) {
            processing.request(listOf(memo.id), JobType.TRANSCRIBE, JobMode.WINDOW)
        }
    }
    val player = TapePlayer(context, library, scope)
    val importer = AudioImporter(context, library)
    val improver = Improver(context, library, settings)
    val backup = Backup(library)
    val folders = FolderImport(context, library, scope, { recorder.state.value.active }, compact = { id, idle ->
        importer.compact(id, settings.get().quality, idle)?.let { player.refresh(it) }
    }) { audio, cassetteId ->
        importer.import(audio.uri, audio.name, audio.title, cassetteId, audio.memoId, follow = false) { length ->
            recordedAt(audio.name, audio.modified, length, System.currentTimeMillis())
        }
    }
    val updater = Updater(context, scope, { recorder.state.value.active })

    fun onStart() = scope.launch {
        settings.update {
            // Flaga została z poprzedniego uruchomienia: sterownik GPU zabił wtedy aplikację.
            if (!it.gpuProbeRunning) it else it.copy(
                gpuProbeRunning = false, llmBackend = LlmBackend.CPU, llmReport = "GPU: zamyka aplikację, używam procesora",
            )
        }
        library.dao.releaseRunning()
        library.audioDir.listFiles { f -> f.name.endsWith(Improver.TEMP) && f.lastModified() < startedAt }?.forEach { it.delete() }
        library.purgeTrash()
        recorder.recover()
        processing.kick()
    }
}

class DyktafonApp : Application() {
    val graph by lazy { Graph(this) }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        graph.onStart()
    }
}

val Context.graph: Graph get() = (applicationContext as DyktafonApp).graph

object Notifications {
    const val RECORDING = "recording"
    const val PROCESSING = "processing"
    const val RECORDING_ID = 1
    const val PROCESSING_ID = 2
    const val IMPORT_ID = 3
    const val COMPACT_ID = 4
    const val DOWNLOAD_ID = 10

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(RECORDING, "Nagrywanie", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(PROCESSING, "Transkrypcja i pobieranie", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }
}

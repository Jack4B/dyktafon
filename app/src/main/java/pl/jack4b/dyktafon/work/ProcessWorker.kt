package pl.jack4b.dyktafon.work

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import java.time.ZonedDateTime
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.MainActivity
import pl.jack4b.dyktafon.Notifications
import pl.jack4b.dyktafon.R
import pl.jack4b.dyktafon.ai.Summarizer
import pl.jack4b.dyktafon.ai.Transcriber
import pl.jack4b.dyktafon.ai.paragraphs
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Power
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.graph

/**
 * Opróżnia kolejkę. Model ładuje się raz na całą serię i znika z pamięci zaraz po niej.
 * Postęp zapisuje się po każdej porcji, więc przerwanie w dowolnej chwili niczego nie psuje.
 */
class ProcessWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val graph = context.graph
    private val dao = graph.library.dao
    private val phone = PhoneState(context)
    private val mode = JobMode.valueOf(inputData.getString(MODE) ?: JobMode.NOW.name)

    private var transcriber: Transcriber? = null
    private var summarizer: Summarizer? = null

    private class Stopped : CancellationException("warunki planu przestały być spełnione")

    override suspend fun getForegroundInfo() = foreground("Przygotowuję model")

    private fun foreground(text: String): ForegroundInfo {
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        val notification: Notification = NotificationCompat.Builder(applicationContext, Notifications.PROCESSING)
            .setSmallIcon(R.drawable.ic_stat_tape)
            .setContentTitle("Dyktafon pracuje")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(
                PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()
        return ForegroundInfo(Notifications.PROCESSING_ID, notification, type)
    }

    private var foregroundAllowed = false

    private suspend fun show(text: String) {
        if (!foregroundAllowed) return
        runCatching { setForeground(foreground(text)) }.onFailure { if (it is CancellationException) throw it }
    }

    override suspend fun doWork(): Result = engineLock.withLock {
        if (dao.nextJob(JobMode.NOW) == null && (mode == JobMode.NOW || dao.nextJob(JobMode.WINDOW) == null)) return@withLock Result.success()
        // Android może odmówić pierwszego planu startowi z tła. Wtedy pracujemy w zwykłym limicie
        // czasu WorkManagera, a resztę dokończy następne uruchomienie.
        runCatching { setForeground(foreground("Przygotowuję model")) }
            .onSuccess { foregroundAllowed = true }
            .onFailure { if (it is CancellationException) throw it }
        if (mode == JobMode.WINDOW) windowRunning = true
        val power = graph.settings.get().power
        val thread = Executors.newSingleThreadExecutor { r ->
            Thread({
                // Wątki silnika dziedziczą priorytet: interfejs i nagrywanie mają zawsze pierwszeństwo.
                Process.setThreadPriority(
                    when (power) {
                        Power.ECO -> Process.THREAD_PRIORITY_BACKGROUND // grupa tła, najoszczędniejsze rdzenie
                        Power.BALANCED -> Process.THREAD_PRIORITY_DEFAULT + 5
                        Power.TURBO -> Process.THREAD_PRIORITY_DEFAULT + 1
                    },
                )
                r.run()
            }, "ai")
        }.asCoroutineDispatcher()
        try {
            withContext(thread) { drain(power) }
        } catch (_: Stopped) {
            // Okno się zamknęło albo odłączono ładowarkę: reszta czeka na następny raz.
        } finally {
            withContext(NonCancellable + thread) {
                transcriber?.close()
                summarizer?.close()
                dao.releaseRunning()
            }
            thread.close()
            windowRunning = false
        }
        graph.processing.kick()
        Result.success()
    }

    private suspend fun drain(power: Power) {
        while (true) {
            checkGate(mode)
            val job = dao.nextJob(JobMode.NOW) ?: (if (mode == JobMode.WINDOW) dao.nextJob(JobMode.WINDOW) else null) ?: return
            if (!graph.models.canRun(job.type)) {
                dao.setJobState(job.id, JobState.FAILED, "Najpierw pobierz model w ustawieniach")
                continue
            }
            dao.setJobState(job.id, JobState.RUNNING)
            try {
                when (job.type) {
                    JobType.TRANSCRIBE -> transcribe(job, power)
                    JobType.SUMMARIZE -> summarize(job)
                    JobType.CLEAN -> clean(job)
                }
            } catch (e: JobGone) {
                // Usunięte przez użytkownika w trakcie.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                dao.setJobState(job.id, JobState.FAILED, e.message ?: "Nie udało się")
            }
        }
    }

    private class JobGone : Exception()

    private suspend fun checkGate(jobMode: JobMode) {
        while (true) {
            val g = gate(
                jobMode, graph.settings.get(), graph.recorder.state.value.active,
                phone.charging, phone.hot, phone.overheating, ZonedDateTime.now(),
            )
            when (g) {
                Gate.GO -> return
                Gate.STOP -> throw Stopped()
                Gate.WAIT -> delay(10_000)
            }
        }
    }

    private suspend fun transcribe(job: Job, power: Power) {
        val memo = dao.memo(job.memoId) ?: return dao.deleteJob(job.id)
        summarizer?.close()
        summarizer = null
        val engine = transcriber ?: Transcriber(applicationContext, graph.models, power.threads).also { transcriber = it }

        val words = dao.jobParts(job.id).flatMap { Transcript.decode(it)?.segments.orEmpty() }.flatMap { it.words }.toMutableList()
        // Wczytany plik mógł się właśnie zmniejszyć i zmienić nazwę, stąd świeży odczyt.
        val file = graph.library.audioFile(dao.memo(memo.id) ?: return dao.deleteJob(job.id))
        check(file.exists()) { "Brak pliku z dźwiękiem" }
        val startedAt = System.nanoTime()
        var waitedNs = 0L
        engine.transcribe(file, job.progressMs) { fresh, doneMs ->
            words += fresh
            // Usunięcie zlecenia z kolejki zatrzymuje je w ciągu jednej porcji.
            val live = dao.saveProgress(job.id, doneMs, Transcript(segments = paragraphs(fresh)).encode()) ?: throw JobGone()
            show("${memo.title}, ${doneMs * 100 / memo.durationMs.coerceAtLeast(1)}%")
            val before = System.nanoTime()
            checkGate(live.mode)
            waitedNs += System.nanoTime() - before
        }
        graph.library.saveTranscript(memo.id, Transcript(segments = paragraphs(words)))
        dao.deleteJob(job.id)

        val seconds = max(0.1f, (System.nanoTime() - startedAt - waitedNs) / 1e9f)
        val audio = (memo.durationMs - job.progressMs) / 1000f
        graph.settings.update { s ->
            if (audio < 10) s else {
                val speed = audio / seconds
                s.copy(measuredSpeed = if (s.measuredSpeed == 0f) speed else s.measuredSpeed * 0.7f + speed * 0.3f)
            }
        }
        if (graph.settings.get().autoSummary && graph.models.canRun(JobType.SUMMARIZE) && words.size > 40) {
            dao.insert(Job(memoId = memo.id, type = JobType.SUMMARIZE, mode = job.mode, createdAt = System.currentTimeMillis()))
        }
    }

    private suspend fun summarize(job: Job) {
        val memo = dao.memo(job.memoId) ?: return dao.deleteJob(job.id)
        check(memo.searchText.isNotBlank()) { "Najpierw potrzebna jest transkrypcja" }
        transcriber?.close()
        transcriber = null
        show("Streszczam: ${memo.title}")
        val engine = summarizer ?: Summarizer.create(applicationContext, graph.models, graph.settings).also { summarizer = it }
        val summary = engine.summarize(memo.searchText)
        if (dao.job(job.id) == null) throw JobGone()
        dao.setSummary(memo.id, summary.encode())
        dao.deleteJob(job.id)
    }

    private suspend fun clean(job: Job) {
        val memo = dao.memo(job.memoId) ?: return dao.deleteJob(job.id)
        show("Odszumiam: ${memo.title}")
        val name = graph.improver.clean(memo) { doneMs ->
            val live = dao.job(job.id) ?: throw JobGone()
            dao.setJobProgress(job.id, doneMs)
            show("Odszumiam: ${memo.title}, ${doneMs * 100 / memo.durationMs.coerceAtLeast(1)}%")
            checkGate(live.mode)
        }
        // Nagranie mogło w międzyczasie zniknąć z kosza.
        if (dao.setClean(memo.id, name) == 0) File(graph.library.audioDir, name).delete()
        dao.deleteJob(job.id)
        dao.memo(memo.id)?.let { graph.player.refresh(it) }
    }

    companion object {
        const val MODE = "mode"

        /** Jeden silnik naraz: dwa modele w pamięci to kilka gigabajtów. */
        private val engineLock = Mutex()

        @Volatile var windowRunning = false
            private set
    }
}

package pl.jack4b.dyktafon.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.Duration
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.ai.ModelStore
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.SettingsStore
import pl.jack4b.dyktafon.data.TapeDao
import pl.jack4b.dyktafon.graph

/** Jedyne miejsce, które uruchamia modele AI. Samo z siebie nigdy tego nie robi: musi istnieć zlecenie. */
class Processing(
    private val context: Context,
    private val dao: TapeDao,
    private val settings: SettingsStore,
    private val models: ModelStore,
) {
    private val work get() = WorkManager.getInstance(context)

    suspend fun request(memoIds: List<String>, type: JobType, mode: JobMode) {
        for (id in memoIds) {
            val old = dao.job(id, type)
            when {
                old == null -> dao.insert(Job(memoId = id, type = type, mode = mode, createdAt = System.currentTimeMillis()))
                old.state != JobState.RUNNING -> dao.requeue(old.id, mode)
            }
        }
        // „W nocy” bez włączonego planu nigdy by nie ruszyło, więc taki wybór włącza plan.
        if (mode == JobMode.WINDOW) settings.update { it.copy(planEnabled = true) }
        kick()
    }

    suspend fun runAllNow() {
        dao.runAllNow()
        kick()
    }

    suspend fun cancel(jobId: Long) = dao.deleteJob(jobId)

    /** Ustawia WorkManagera i budzik zgodnie z kolejką i planem. Bezpieczne do wołania wielokrotnie. */
    suspend fun kick() {
        val waiting = dao.queue().first().filter { it.job.state != JobState.FAILED && models.canRun(it.job.type) }
        if (waiting.any { it.job.mode == JobMode.NOW }) {
            work.enqueueUniqueWork(
                "now",
                // Dopięcie, nie KEEP: zlecenie dodane tuż przed końcem pracy nie może przepaść.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<ProcessWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setInputData(workDataOf(ProcessWorker.MODE to JobMode.NOW.name))
                    .build(),
            )
        }
        val s = settings.get()
        if (s.planEnabled && waiting.any { it.job.mode == JobMode.WINDOW }) {
            val now = ZonedDateTime.now()
            val open = s.window.nextOpen(now)
            work.enqueueUniqueWork(
                "window",
                // Trwającej pracy nie przerywamy; czekającą podmieniamy, bo plan mógł się zmienić.
                if (ProcessWorker.windowRunning) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ProcessWorker>()
                    .setInputData(workDataOf(ProcessWorker.MODE to JobMode.WINDOW.name))
                    .setInitialDelay(Duration.between(now, open))
                    .setConstraints(
                        Constraints.Builder().setRequiresCharging(s.onlyCharging).setRequiresBatteryNotLow(true).build(),
                    )
                    .build(),
            )
            alarm(open.takeIf { it.isAfter(now) })
        } else {
            if (!ProcessWorker.windowRunning) work.cancelUniqueWork("window")
            alarm(null)
        }
    }

    /** WorkManager w uśpieniu potrafi się spóźnić o godziny; budzik pilnuje początku okna. */
    private fun alarm(at: ZonedDateTime?) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, WindowAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        if (at == null) {
            manager.cancel(intent)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), intent)
        }
    }
}

/** Model, który trzeba najpierw pobrać; odszumianie ma swój w aplikacji. */
val JobType.model: ModelSpec? get() = when (this) {
    JobType.TRANSCRIBE -> ModelSpec.POLISH
    JobType.SUMMARIZE -> ModelSpec.SUMMARY
    JobType.CLEAN -> null
}

fun ModelStore.canRun(type: JobType) = when (type) {
    JobType.TRANSCRIBE -> speech != null
    else -> type.model?.let { isReady(it) } != false
}

/** Stan telefonu w chwili pytania. */
class PhoneState(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)

    val charging get() = battery.isCharging
    val hot get() = power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    val overheating get() = power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
}

enum class Gate { GO, WAIT, STOP }

/** Czy praca może iść dalej. Sprawdzane między porcjami, czyli co kilka sekund pracy. */
fun gate(mode: JobMode, s: Settings, recording: Boolean, charging: Boolean, hot: Boolean, overheating: Boolean, now: ZonedDateTime): Gate =
    when {
        mode == JobMode.WINDOW && (!s.planEnabled || !s.window.isOpen(now) || (s.onlyCharging && !charging)) -> Gate.STOP
        recording -> Gate.WAIT // nagrywanie zawsze ma pierwszeństwo
        overheating -> Gate.WAIT
        s.pauseWhenHot && hot -> Gate.WAIT
        else -> Gate.GO
    }

class WindowAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = kickAsync(context)
}

/** Po restarcie, aktualizacji i zmianie czasu budzik trzeba ustawić od nowa. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ACTIONS) kickAsync(context)
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED,
        )
    }
}

private fun BroadcastReceiver.kickAsync(context: Context) {
    val pending = goAsync()
    val graph = context.graph
    graph.scope.launch {
        try {
            graph.processing.kick()
        } finally {
            pending.finish()
        }
    }
}

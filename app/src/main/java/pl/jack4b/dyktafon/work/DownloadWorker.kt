package pl.jack4b.dyktafon.work

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import kotlinx.coroutines.CancellationException
import pl.jack4b.dyktafon.Notifications
import pl.jack4b.dyktafon.R
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.graph

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val spec = ModelSpec.valueOf(inputData.getString(SPEC)!!)

    override suspend fun getForegroundInfo() = info(0f)

    private fun info(fraction: Float) = ForegroundInfo(
        Notifications.DOWNLOAD_ID + spec.ordinal,
        NotificationCompat.Builder(applicationContext, Notifications.PROCESSING)
            .setSmallIcon(R.drawable.ic_stat_tape)
            .setContentTitle("Pobieranie: ${spec.title}")
            .setProgress(100, (fraction * 100).toInt(), false)
            .setOngoing(true)
            .setSilent(true)
            .build(),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    override suspend fun doWork(): Result {
        val models = applicationContext.graph.models
        return try {
            runCatching { setForeground(info(0f)) }.onFailure { if (it is CancellationException) throw it }
            var shown = -1
            models.download(spec) { f ->
                val percent = (f * 100).toInt()
                if (percent != shown) {
                    shown = percent
                    runCatching { setForeground(info(f)) }.onFailure { if (it is CancellationException) throw it }
                }
            }
            applicationContext.graph.processing.kick()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            // Ponawianie nie pomoże, np. brak miejsca.
            models.fail(spec, e.message ?: "Nie udało się pobrać")
            Result.failure()
        } catch (e: IOException) {
            if (runAttemptCount < 5) {
                Result.retry()
            } else {
                models.fail(spec, e.message ?: "Nie udało się pobrać")
                Result.failure()
            }
        }
    }

    companion object {
        private const val SPEC = "spec"

        fun start(context: Context, spec: ModelSpec, wifiOnly: Boolean) {
            context.graph.models.markWaiting(spec)
            WorkManager.getInstance(context).enqueueUniqueWork(
                "model-${spec.name}", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DownloadWorker>()
                    .setInputData(workDataOf(SPEC to spec.name))
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                            .build(),
                    )
                    .build(),
            )
        }

        fun cancel(context: Context, spec: ModelSpec) {
            WorkManager.getInstance(context).cancelUniqueWork("model-${spec.name}")
            context.graph.models.markStopped(spec)
        }
    }
}

package pl.jack4b.dyktafon.audio

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.MainActivity
import pl.jack4b.dyktafon.Notifications
import pl.jack4b.dyktafon.R
import pl.jack4b.dyktafon.graph

/** Trzyma mikrofon przy życiu przy zgaszonym ekranie i pokazuje sterowanie w powiadomieniu. */
class RecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val recorder = graph.recorder
        when (intent?.action) {
            STOP -> recorder.stop()
            PAUSE -> recorder.togglePause()
        }
        if (!watching) {
            watching = true
            ServiceCompat.startForeground(
                this, Notifications.RECORDING_ID, notification(recorder.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
            scope.launch {
                recorder.state.distinctUntilChangedBy { Triple(it.active, it.paused, it.elapsedMs / 1000) }.collect {
                    if (it.active) {
                        if (NotificationManagerCompat.from(this@RecorderService).areNotificationsEnabled()) {
                            @Suppress("MissingPermission")
                            NotificationManagerCompat.from(this@RecorderService)
                                .notify(Notifications.RECORDING_ID, notification(it))
                        }
                    } else {
                        ServiceCompat.stopForeground(this@RecorderService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(s: RecorderState): Notification {
        val sec = s.elapsedMs / 1000
        return NotificationCompat.Builder(this, Notifications.RECORDING)
            .setSmallIcon(R.drawable.ic_tile_rec)
            .setContentTitle(if (s.paused) "Pauza" else "Nagrywanie")
            .setContentText("%s, %d:%02d".format(s.target.label, sec / 60, sec % 60))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .addAction(0, if (s.paused) "Wznów" else "Pauza", action(PAUSE))
            .addAction(0, "Stop", action(STOP))
            .build()
    }

    private fun action(name: String) = PendingIntent.getService(
        this, name.hashCode(), Intent(this, RecorderService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        scope.cancel()
        graph.recorder.stop()
        super.onDestroy()
    }

    companion object {
        private const val STOP = "stop"
        private const val PAUSE = "pause"

        fun launch(context: Context) = context.startForegroundService(Intent(context, RecorderService::class.java))
    }
}

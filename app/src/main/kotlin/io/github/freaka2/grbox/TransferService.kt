package io.github.freaka2.grbox

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Keeps the phone working on an import while it is locked, and reports in a notification. */
class TransferService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val session by lazy { (application as GrBoxApplication).session }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GR-Box:import")
            .apply { setReferenceCounted(false) }
    }
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = NotificationChannel(CHANNEL, "Import des photos", NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
        manager.cancel(RESULT_ID)
        ServiceCompat.startForeground(
            this, PROGRESS_ID, progress(session.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        wakeLock.acquire(MAX_DURATION_MS)
        watcher?.cancel()
        watcher = scope.launch {
            var shown: Pair<Int?, Any?>? = null
            var imported = false
            session.state.takeWhile { it.working }.collect { state ->
                // Android drops notifications that are updated too often.
                val news = state.progress?.done to (state.progress?.reconnecting ?: state.step)
                imported = imported || state.progress != null
                if (news != shown) manager.notify(PROGRESS_ID, progress(state))
                shown = news
            }
            val text = session.state.value.message
            ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            if (text != null) manager.notify(RESULT_ID, result(text, imported))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
    }

    private fun progress(state: UiState): Notification {
        val progress = state.progress
        return notification()
            .setContentTitle(
                when {
                    progress != null -> "Import des photos"
                    state.step != null -> "Connexion à l'appareil"
                    else -> "Extinction de l'appareil…"
                },
            )
            .setContentText(
                progress?.let { "${it.done} sur ${it.total}" + if (it.reconnecting) " · $RECONNECTING" else "" } ?: state.step,
            )
            .setProgress(progress?.total ?: 0, progress?.done ?: 0, progress == null)
            .setOngoing(true)
            .build()
    }

    private fun result(text: String, imported: Boolean): Notification =
        notification()
            .setContentTitle(if (imported) "Import terminé" else "Rien n'a été importé")
            .setContentText(text.replace('\n', ' '))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()

    private fun notification(): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
    }

    companion object {
        private const val CHANNEL = "import"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val MAX_DURATION_MS = 3 * 60 * 60 * 1000L

        /** Must be called while the app is on screen. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
    }
}

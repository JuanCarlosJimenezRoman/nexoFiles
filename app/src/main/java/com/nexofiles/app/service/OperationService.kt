package com.nexofiles.app.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nexofiles.app.MainActivity
import com.nexofiles.app.R
import com.nexofiles.app.core.OperationHub
import com.nexofiles.app.core.TaskStatus
import com.nexofiles.app.core.formatBytes
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/** Keeps the process alive during a long operation and shows it in a notification. */
class OperationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "Operaciones de archivos", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter the foreground first: Android requires it even if the operation just ended.
        try {
            ServiceCompat.startForeground(this, ID, notification(OperationHub.status), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (_: IllegalStateException) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            PAUSE -> OperationHub.togglePause()
            CANCEL -> OperationHub.cancel()
        }
        if (!watching) {
            watching = true
            scope.launch {
                snapshotFlow { OperationHub.status to OperationHub.paused }.collectLatest { (status, _) ->
                    if (status == null) { ServiceCompat.stopForeground(this@OperationService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
                    else {
                        getSystemService(NotificationManager::class.java).notify(ID, notification(status))
                        delay(400) // Android drops notifications that update too often.
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 ends dataSync services after six hours; the operation goes on while the app is alive. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun action(name: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, OperationService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(status: TaskStatus?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(if (OperationHub.paused) "En pausa" else status?.label ?: "Finalizando")
        if (status != null) {
            builder.setContentText("${status.complete}/${status.total} · ${formatBytes(status.bytes)}")
                .setProgress(status.total, status.complete, status.total <= 1)
            if (status.cancellable) {
                builder.addAction(0, if (OperationHub.paused) "Reanudar" else "Pausar", action(PAUSE, 1))
                builder.addAction(0, "Cancelar", action(CANCEL, 2))
            }
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "operations"
        private const val ID = 41
        private const val PAUSE = "com.nexofiles.app.PAUSE"
        private const val CANCEL = "com.nexofiles.app.CANCEL"
        fun start(context: Context) {
            // Refused when the app is already in the background; the operation still runs without it.
            try { ContextCompat.startForegroundService(context, Intent(context, OperationService::class.java)) }
            catch (_: IllegalStateException) {}
        }
    }
}

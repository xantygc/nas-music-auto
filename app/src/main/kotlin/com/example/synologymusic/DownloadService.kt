package com.example.synologymusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Mantiene viva la descarga de música y muestra su progreso en una notificación (con botón Cancelar). */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private companion object { const val CH = "downloads"; const val ID = 4201; const val DONE_ID = 4202; const val CANCEL = "com.nasmusicauto.app.CANCEL_DOWNLOAD" }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) { Downloads.cancel(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Descargas de música", NotificationManager.IMPORTANCE_LOW))
        val first = build(0, 1, "Preparando descarga…")
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, first)
        scope.launch {
            while (Downloads.active) {
                val (done, total) = Downloads.progress ?: (0 to 1)
                nm.notify(ID, build(done, total, Downloads.currentTitle))
                delay(700)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            Downloads.status?.let { msg ->
                nm.notify(DONE_ID, Notification.Builder(this@DownloadService, CH).setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("NAS Music Auto").setContentText(msg).setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(this@DownloadService, 0, Intent(this@DownloadService, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build())
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(done: Int, total: Int, title: String): Notification {
        val cancel = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH).setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true)
            .setContentTitle("Descargando música (${done + 1} de $total)").setContentText(title)
            .setProgress(total, done, false)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, "Cancelar", cancel).build()).build()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

package com.bishalaryal.nodepocket

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Foreground service that keeps the local dev server alive while the user
 * switches apps. The process itself is owned by [Runtime]; this service
 * only provides the persistent notification with a Stop action.
 */
class ServerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Runtime.stopServer(this)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val stopSharing = intent?.action == ACTION_STOP_SHARING
        if (stopSharing) Sharing.stop()
        // After Stop sharing, rebuild the notification from live state so it
        // never claims sharing that already ended (activity may be gone).
        val port = if (stopSharing) Runtime.serverPort
        else intent?.getIntExtra(EXTRA_PORT, 0) ?: 0
        val project = if (stopSharing) Runtime.serverProjectName ?: ""
        else intent?.getStringExtra(EXTRA_PROJECT) ?: ""
        val sharing = !stopSharing &&
            (intent?.getBooleanExtra(EXTRA_SHARING, false) ?: false)
        val link = if (stopSharing) "" else intent?.getStringExtra(EXTRA_LINK) ?: ""
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Local server", NotificationManager.IMPORTANCE_LOW)
        )
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                when {
                    sharing && project.isNotEmpty() -> "$project — sharing publicly"
                    sharing -> "NodePocket — sharing publicly"
                    project.isEmpty() -> "NodePocket local server"
                    else -> "$project — local server"
                }
            )
            .setContentText(
                if (sharing && link.isNotEmpty()) link
                else "http://127.0.0.1:$port/ — tap to open preview"
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
        if (sharing) {
            val stopSharingIntent = PendingIntent.getService(
                this, 2,
                Intent(this, ServerService::class.java).setAction(ACTION_STOP_SHARING),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Stop sharing", stopSharingIntent).build())
        }
        builder.addAction(Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Stop server", stopIntent).build())
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_STICKY
    }

    companion object {
        const val ACTION_STOP = "com.bishalaryal.nodepocket.STOP_SERVER"
        const val ACTION_STOP_SHARING = "com.bishalaryal.nodepocket.STOP_SHARING"
        const val EXTRA_PORT = "port"
        const val EXTRA_PROJECT = "project"
        const val EXTRA_SHARING = "sharing"
        const val EXTRA_LINK = "link"
        private const val CHANNEL = "local_server"
        private const val NOTIF_ID = 42
    }
}

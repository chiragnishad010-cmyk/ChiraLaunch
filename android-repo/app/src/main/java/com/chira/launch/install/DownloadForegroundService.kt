package com.chira.launch.install

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.chira.launch.ChiraApplication
import com.chira.launch.R

class DownloadForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.chira.launch.action.DOWNLOAD_START"
        const val ACTION_CANCEL = "com.chira.launch.action.DOWNLOAD_CANCEL"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PROGRESS = "extra_progress"
        const val EXTRA_MAX = "extra_max"
        private const val NOTIFICATION_ID = 4201
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.download_channel_name)
                val progress = intent.getIntExtra(EXTRA_PROGRESS, 0)
                val max = intent.getIntExtra(EXTRA_MAX, 100)
                startForeground(NOTIFICATION_ID, buildNotification(title, progress, max))
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(title: String, progress: Int, max: Int): Notification {
        val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            0,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, ChiraApplication.DOWNLOAD_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(if (max > 0) "$progress / $max files" else "Preparing download...")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(max, progress, max <= 0)
            .addAction(0, getString(R.string.action_cancel), cancelPending)
            .build()
    }
}

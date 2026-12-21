package io.github.g_c_3.ardour

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper

// Keeps a download going while the app is in the background (DECISIONS.md 332): a foreground service of the data sync kind with an
// ongoing notification that shows the progress and a Pause button. It does no downloading itself (`Transfers` does) and stops when
// none is running. A private transfer shows no name and nothing on the lock screen.
class DownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (Transfers.running() == 0) {
                leave()
                return
            }
            try { getSystemService(NotificationManager::class.java).notify(ID, build()) } catch (e: Exception) { /* no notification allowed */ }
            handler.postDelayed(this, 700L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) Transfers.pauseAll(this)
        channels(this)
        try {
            startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "foreground failed ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    // Android 15 stops this kind of service after six hours in a day: the transfers that can carry on are paused, so the owner
    // can tap Resume.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Trace.log("DOWNLOAD", "service timeout")
        Transfers.pauseAll(this)
        leave()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun leave() {
        handler.removeCallbacks(tick)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(): Notification {
        val running = Transfers.snapshot(this).filter { it.phase == Transfers.Phase.RUNNING }
        val anyPrivate = running.any { it.priv }
        val title = when {
            running.isEmpty() -> "Downloads"
            running.size == 1 -> if (anyPrivate) "Private download" else running[0].name
            else -> "${running.size} downloads"
        }
        val known = running.filter { it.total > 0L }
        val total = known.sumOf { it.total }
        val done = known.sumOf { it.bytes }
        val sure = running.isNotEmpty() && known.size == running.size && total > 0L
        val percent = if (sure) (done * 100L / total).toInt().coerceIn(0, 100) else 0
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, DownloadsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (sure) "$percent%" else "Downloading")
            .setProgress(100, percent, !sure)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .setVisibility(if (anyPrivate) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
        if (running.any { it.canPause }) {
            val pause = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Pause", pause).build())
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val CHANNEL_DONE = "downloads_done"
        private const val ID = 4201
        private const val ACTION_PAUSE = "io.github.g_c_3.ardour.PAUSE_DOWNLOADS"

        // Called when a transfer starts or resumes, from the screen the owner tapped on.
        fun ensure(context: Context) {
            try {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            } catch (e: Exception) {
                Trace.log("DOWNLOAD", "service start failed ${e.javaClass.simpleName}")
            }
        }

        // A short note that a file is saved or a download failed; a private one gives no name. Shown only where the phone allows it.
        fun finished(context: Context, name: String, priv: Boolean, ok: Boolean) {
            try {
                channels(context)
                val openApp = PendingIntent.getActivity(context, 2, Intent(context, DownloadsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val note = Notification.Builder(context, CHANNEL_DONE)
                    .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                    .setContentTitle(if (ok) "Download finished" else "Download failed")
                    .setContentText(if (priv) "Private download" else name)
                    .setAutoCancel(true)
                    .setContentIntent(openApp)
                    .setVisibility(if (priv) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
                    .build()
                context.getSystemService(NotificationManager::class.java).notify((System.currentTimeMillis() % 1000000L).toInt() + 5000, note)
            } catch (e: Exception) {
                Trace.log("DOWNLOAD", "finish note failed ${e.javaClass.simpleName}")
            }
        }

        private fun channels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads running", NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }
}

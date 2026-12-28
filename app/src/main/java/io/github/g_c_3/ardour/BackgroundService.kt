package io.github.g_c_3.ardour

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings

// Keeps the app running while a page is still loading, or while chosen files may still be uploading, when the owner leaves it, for
// at most the time chosen in Settings (DECISIONS.md 366, 368, 370). 5 minutes by default. It does no work itself; it only asks the system not to pause the
// app, with a notification that names no page. The page cannot say when its upload ends, so that hold simply times out.
class BackgroundService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!needed()) {
                leave(if (!wanted) "back" else if (SystemClock.elapsedRealtime() >= deadline) "time up" else "done")
                return
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            Trace.log("BACKGROUND", "foreground failed ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        instance = this
        if (intent?.action == ACTION_STOP) {
            filesAt = 0L
            upload = false
            leave("stop button")
            return START_NOT_STICKY
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = leave("system time limit")

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        instance = null
        super.onDestroy()
    }

    private fun leave(why: String) {
        Trace.log("BACKGROUND", "service ends: $why")
        wanted = false
        handler.removeCallbacks(tick)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(): Notification {
        createChannel(this)
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val stop = PendingIntent.getService(this, 6, Intent(this, BackgroundService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Ardour is finishing in the background")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop", stop).build())
        if (open != null) builder.setContentIntent(PendingIntent.getActivity(this, 5, open, PendingIntent.FLAG_IMMUTABLE))
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "background"
        private const val ID = 4301
        private const val ACTION_STOP = "io.github.g_c_3.ardour.STOP_BACKGROUND"

        private var instance: BackgroundService? = null
        private var wanted = false // the app is off the screen
        private var filesAt = 0L // when files were last chosen for upload
        private var upload = false // files were chosen shortly before Ardour was left
        private var deadline = 0L // when the chosen time is over
        var loading = false // the browser screen says whether its page is loading
        private val loadingApps = HashSet<Any>() // app windows whose page is loading
        private val shown = HashSet<Activity>() // Ardour's screens that are on the display now
        private var watching = false

        private fun busy() = loading || loadingApps.isNotEmpty()

        private fun needed() = wanted && SystemClock.elapsedRealtime() < deadline && (busy() || upload)

        fun appLoading(window: Any, on: Boolean) {
            if (on) loadingApps.add(window) else loadingApps.remove(window)
        }

        // Ardour has left the screen only when none of its screens is on it: Settings or History over the browser is not leaving.
        // Called by the browser screen and the app window as they are created, before they start.
        fun watch(first: Activity) {
            if (watching) return
            watching = true
            first.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    shown.add(activity)
                    back()
                }

                override fun onActivityStopped(activity: Activity) {
                    shown.remove(activity)
                    // A turned or closing screen is not the owner leaving.
                    if (shown.isEmpty() && !activity.isChangingConfigurations && !activity.isFinishing) left(activity.applicationContext)
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }

        fun filesChosen() {
            filesAt = SystemClock.elapsedRealtime()
        }

        // Android allows no foreground service without a notification, so hiding it is the owner's switch in the phone's settings
        // (DECISIONS.md 370). This says what that switch reads now.
        fun notificationShown(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        // Android's page for this one category; downloads keep their own. The category is made first so that the page exists.
        fun openNotificationSettings(activity: Activity) {
            createChannel(activity)
            val one = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
            try {
                activity.startActivity(one)
            } catch (e: Exception) {
                Trace.log("BACKGROUND", "channel settings failed ${e.javaClass.simpleName}")
                try {
                    activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
                } catch (second: Exception) {
                    Trace.log("BACKGROUND", "app settings failed ${second.javaClass.simpleName}")
                }
            }
        }

        private fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Finishing in the background", NotificationManager.IMPORTANCE_LOW))
        }

        // Ardour left the screen. Android allows the start as the app leaves a visible screen.
        private fun left(context: Context) {
            val minutes = Prefs.keepMinutes(context)
            val now = SystemClock.elapsedRealtime()
            upload = filesAt != 0L && now - filesAt < minutes * 60_000L
            deadline = now + minutes * 60_000L
            wanted = true
            Trace.log("BACKGROUND", "left loading=${busy()} upload=$upload minutes=$minutes shown=${notificationShown(context)}")
            if (!needed()) return
            try {
                context.startForegroundService(Intent(context, BackgroundService::class.java))
            } catch (e: Exception) {
                Trace.log("BACKGROUND", "service start failed ${e.javaClass.simpleName}")
            }
        }

        // Back on screen. A service still starting sees `wanted` and ends itself.
        private fun back() {
            if (wanted) Trace.log("BACKGROUND", "back loading=${busy()}")
            wanted = false
            instance?.leave("back")
        }
    }
}

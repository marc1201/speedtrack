package speedtrack.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps location on while a path is recorded and the app is not on screen, by Marc's word of
 * 2026-12-22, "go for 5 and 7 (as long as the maps.google.com we use is free)": a foreground service
 * of type location, whose notification is Android's counterpart of the indicator that iOS shows
 * meanwhile. SpeedMonitor starts it on the screen when tracking starts or resumes, and ends it when
 * tracking pauses or stops. It holds nothing itself: SpeedMonitor follows location and records the
 * path, and the service keeps the app's process, with the path in it, and the access to location
 * that the user granted while the app is in use. The app never asks for background location.
 */
class RecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android ends the app if a service started for the foreground does not call this, also
        // when tracking paused before the service came up.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(notificationId, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(notificationId, notification())
        }
        running = this
        if (!isWanted) end()
        // Not started again after Android ends the app: the path, in memory only, is gone then.
        return START_NOT_STICKY
    }

    /** Whether the app ended this service, which a path that pauses or stops does. */
    private var ended = false

    override fun onDestroy() {
        if (running === this) running = null
        // Android ended the service while the path is recorded, which it documents only together
        // with the app's process. Should it happen with the process alive, the path pauses, so that
        // location never goes on off screen without the notification.
        if (!ended && isWanted) SpeedMonitor.shared(applicationContext).pauseTracking()
        super.onDestroy()
    }

    private fun end() {
        ended = true
        running = null
        stopSelf()
    }

    /**
     * The notification while a path is recorded. It says that a journey is being recorded and
     * nothing more, because it shows on the lock screen: no speed, place or time. A tap opens the
     * app as its icon does, on the screen as it was, or on a new one after the app was swiped away.
     */
    private fun notification(): Notification {
        // Low: no sound, but its icon shows in the status bar.
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channelId, "Route tracking", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent.makeMainActivity(ComponentName(this, MainActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, channelId)
            // The app icon's gauge, as on the tab of the speed.
            .setSmallIcon(R.drawable.tab_speed)
            .setContentTitle(recordingNotice)
            .setShowWhen(false)
            .setContentIntent(open)
        // At once, not after the ten seconds that Android 12 and later may wait.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    companion object {
        private const val notificationId = 1
        private const val channelId = "tracking"

        /** The notification's one line. */
        const val recordingNotice = "Recording a journey"

        /** Whether a path is recorded, as SpeedMonitor last said. Everything here runs on the main thread. */
        private var isWanted = false

        /**
         * The service once it is in the foreground, which [stop] ends. One that is still coming up
         * ends itself, because a service stopped before it is in the foreground ends the app. It is
         * cleared when the service ends, so it keeps nothing alive.
         */
        @SuppressLint("StaticFieldLeak")
        private var running: RecordingService? = null

        /** Called on the screen, the only place where Android lets an app start this service. */
        fun start(context: Context) {
            isWanted = true
            context.startForegroundService(Intent(context, RecordingService::class.java))
        }

        fun stop() {
            isWanted = false
            running?.end()
        }
    }
}

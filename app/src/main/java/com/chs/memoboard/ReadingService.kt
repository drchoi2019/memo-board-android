package com.chs.memoboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/** Keeps the app and the processor awake while a post is read in the background or with the screen off. */
class ReadingService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val reader = AppState.get(this).reader
        if (intent?.action == STOP) reader.stop()
        if (!reader.speaking) { stopSelf(); return START_NOT_STICKY }

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Reading aloud", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ReadingService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(intent?.getStringExtra(TITLE).orEmpty())
            .setContentText("Reading aloud")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (lock == null) lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MemoBoard:reading").apply { acquire() }
        return START_NOT_STICKY
    }

    /** Swiping the app away ends the reading. */
    override fun onTaskRemoved(rootIntent: Intent?) = AppState.get(this).reader.stop()

    override fun onDestroy() {
        lock?.release()
        lock = null
        super.onDestroy()
    }

    companion object {
        const val TITLE = "title"
        private const val STOP = "stop"
        private const val CHANNEL = "reading"
    }
}

package org.pbdrop.android.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import org.pbdrop.android.MainActivity
import org.pbdrop.android.R
import org.pbdrop.android.data.SharedPrefsBookRepository
import org.pbdrop.android.net.LocalAddresses

/** Foreground service hosting [BookServer] plus its notification and wake lock. */
class BookServerService : Service() {

    private val bookServer = BookServer()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: DEFAULT_PORT
        startForegroundNotification()
        startServer(port)
        return START_STICKY
    }

    private fun startServer(port: Int) {
        acquireWakeLock()
        val result = runCatching {
            bookServer.start(port) { p ->
                BookHttpRouter(p, applicationContext, SharedPrefsBookRepository(this))
            }
        }
        if (result.isSuccess) {
            running = true
            currentPort = port
            updateNotification(getString(R.string.notif_running_text, addressSummary(port)))
        } else {
            running = false
            bookServer.stop()
            updateNotification(getString(R.string.notif_error_text))
            stopSelf()
        }
    }

    private fun addressSummary(port: Int): String {
        val addresses = LocalAddresses.list()
        return if (addresses.isEmpty()) {
            "<phone-ip>:$port"
        } else {
            addresses.joinToString(", ") { "http://${it.ip}:$port" }
        }
    }

    private fun startForegroundNotification() {
        createChannel()
        val notification = buildNotification(getString(R.string.notif_running_title), "")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(getString(R.string.notif_running_title), text))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val contentIntent =
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BookServerService::class.java).setAction(ACTION_STOP),
            flags
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notif_stop), stopIntent)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
        wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        bookServer.stop()
        releaseWakeLock()
        running = false
        currentPort = DEFAULT_PORT
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PORT = "port"
        const val ACTION_STOP = "org.pbdrop.android.action.STOP"
        const val DEFAULT_PORT = 8000

        private const val CHANNEL_ID = "pbdrop-server"
        private const val NOTIFICATION_ID = 1
        private const val WAKE_LOCK_TAG = "pbdrop:server"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L

        @Volatile
        var running = false
            private set

        @Volatile
        var currentPort = DEFAULT_PORT
            private set
    }
}
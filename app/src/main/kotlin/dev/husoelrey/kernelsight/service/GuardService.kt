package dev.husoelrey.kernelsight.service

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
import androidx.core.app.NotificationCompat
import dev.husoelrey.kernelsight.MainActivity
import dev.husoelrey.kernelsight.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Foreground Service keeping KernelSight NetGuard (background blocker + foreground speed cap)
 * active reliably in the background with a 1-tap Stop button.
 */
class GuardService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updateJob: Job? = null

    companion object {
        private const val CHANNEL_ID = "kernelsight_netguard"
        private const val NOTIF_ID = 4042
        private const val ACTION_START = "dev.husoelrey.kernelsight.guard.START"
        private const val ACTION_STOP = "dev.husoelrey.kernelsight.guard.STOP"

        fun start(context: Context) {
            val intent = Intent(context, GuardService::class.java).setAction(ACTION_START)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GuardService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        GuardSession.ensureInit(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP) {
            GuardSession.stopGuard()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildNotification("NetGuard Active", "Protecting selected apps...")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        GuardSession.startGuard(this)
        observeStatus()
        return START_NOT_STICKY
    }

    private fun observeStatus() {
        updateJob?.cancel()
        updateJob = serviceScope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            var lastText: String? = null
            combine(
                GuardSession.status,
                GuardSession.rules,
                GuardSession.liveStats
            ) { status, rules, stats ->
                val savedBytes = stats.values.sumOf { it.bgDroppedBytes + it.throttledBytes }
                val savedMb = String.format(Locale.US, "%.1f MB", savedBytes / 1_048_576f)
                val fg = status.foregroundAppLabel.ifBlank { "-" }
                val text = "${rules.size} apps · Screen: $fg · Saved $savedMb"
                Pair(status.active, text)
            }.collect { (active, text) ->
                if (!active) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (text != lastText) {
                    lastText = text
                    nm.notify(NOTIF_ID, buildNotification("KernelSight NetGuard", text))
                }
            }
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 10, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, GuardService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(
            this, 11, stopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "NetGuard Protection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active eBPF background blocker & foreground speed limiter"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        updateJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}

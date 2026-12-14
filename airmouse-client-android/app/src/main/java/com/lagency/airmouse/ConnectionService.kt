package com.lagency.airmouse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lagency.airmouse.network.ConnectionHolder
import com.lagency.airmouse.ui.AppLocale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps the connection alive while the phone is locked or the app is in the background.
 *
 * Without it Android freezes the app's threads shortly after the screen turns off: the heartbeat to the
 * computer stops, the host drops the "silent" session and the user comes back to a lost connection.
 * The service is a foreground service (pinned notification), holds a partial wake lock so the heartbeat
 * keeps running and a Wi-Fi lock so the radio does not go to sleep. It stops itself as soon as the
 * connection ends.
 */
class ConnectionService : Service() {

    companion object {
        private const val CHANNEL_ID = "connection"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_DISCONNECT = "com.lagency.airmouse.action.DISCONNECT"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ConnectionService::class.java))
        }
    }

    private val network = ConnectionHolder.networkService
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /** Strings in the language chosen in the app (a service does not get per-app languages before Android 13). */
    private fun text(id: Int, vararg args: Any): String = AppLocale.context(this).getString(id, *args)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            scope.launch {
                network.sendSystemAction("disconnect")
                network.disconnect()
                network.announceDisconnected(text(R.string.notif_disconnected_msg))
                stopSelf()
            }
            return START_NOT_STICKY
        }

        showForeground(buildNotification(transport = null))

        // keep the notification text current and end the service together with the connection
        scope.launch {
            network.connected.collect { connected -> if (!connected) stopSelf() }
        }
        scope.launch {
            combine(network.usingUdp, network.rtt) { udp, rtt -> udp to rtt }.collect { (udp, rtt) ->
                val text = if (udp && rtt >= 0) "UDP · $rtt ms" else if (udp) "UDP" else "TCP"
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notification

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, text(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
            description = text(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(transport: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            ControlActivity.intent(this, offline = false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnect = PendingIntent.getService(
            this, 1,
            Intent(this, ConnectionService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val host = network.hostName
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_airmouse)
            .setContentTitle(if (host.isNullOrEmpty()) text(R.string.notif_connected) else text(R.string.notif_connected_to, host))
            .setContentText(transport ?: text(R.string.notif_tap_open))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, text(R.string.disconnect), disconnect)
            .build()
    }

    private fun showForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ------------------------------------------------------------------ locks

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "airmouse:connection").apply {
                setReferenceCounted(false)
                acquire()
            }
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "airmouse:connection").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseLocks() {
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wakeLock = null
        wifiLock = null
    }
}

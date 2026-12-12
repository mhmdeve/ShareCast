package com.mhmdeve.fileserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service that owns the HTTP file server so sharing keeps working
 * with the screen off or the app in the background. Also advertises the
 * server on the local network (mDNS / NSD) so other phones running the app
 * can discover it without typing an IP address.
 */
class ServerService : Service() {

    private var httpServer: HttpFileServer? = null
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }

        val rootUri = intent?.getStringExtra(EXTRA_ROOT_URI)?.let { Uri.parse(it) }
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "File Server"
        val password = intent?.getStringExtra(EXTRA_PASSWORD) ?: ""
        val port = intent?.getIntExtra(EXTRA_PORT, 8080) ?: 8080

        if (rootUri == null) {
            State.error = "No folder selected"
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundWithNotification(name, port)

        try {
            httpServer?.stop()
            val server = HttpFileServer(this, rootUri, name, password, port)
            server.start()
            httpServer = server
            State.isRunning = true
            State.serverName = name
            State.port = port
            State.passwordRequired = password.isNotEmpty()
            State.error = null
            acquireLocks()
            registerNsd(name, port, password.isNotEmpty())
        } catch (e: Exception) {
            State.isRunning = false
            State.error = when {
                e.message?.contains("EADDRINUSE") == true ||
                    e.message?.contains("Address already in use") == true ->
                    "Port $port is already in use. Try another port."
                else -> "Could not start server: ${e.message}"
            }
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun stopServer() {
        try { httpServer?.stop() } catch (_: Exception) {}
        httpServer = null
        unregisterNsd()
        releaseLocks()
        State.isRunning = false
    }

    private fun startForegroundWithNotification(name: String, port: Int) {
        val channelId = "file_server"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "File Server", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, ServerActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val ips = Util.localIpAddresses()
        val address = if (ips.isNotEmpty()) "http://${ips[0]}:$port" else "Port $port"
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Sharing files: $name")
            .setContentText(address)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun acquireLocks() {
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "WiFiFileShare:server")
                .apply { setReferenceCounted(false); acquire() }
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WiFiFileShare:server")
                .apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) {}
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wifiLock = null
        wakeLock = null
    }

    private fun registerNsd(name: String, port: Int, passwordRequired: Boolean) {
        try {
            unregisterNsd()
            val manager = getSystemService(Context.NSD_SERVICE) as NsdManager
            nsdManager = manager
            val info = NsdServiceInfo().apply {
                serviceName = name
                serviceType = SERVICE_TYPE
                setPort(port)
                setAttribute("pw", if (passwordRequired) "1" else "0")
                setAttribute("app", "WiFiFileShare")
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            }
            registrationListener = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            // Discovery is a bonus; manual IP entry still works.
        }
    }

    private fun unregisterNsd() {
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
        } catch (_: Exception) {}
        registrationListener = null
    }

    /** Observable state for the UI (same process). */
    object State {
        @Volatile var isRunning: Boolean = false
        @Volatile var serverName: String = ""
        @Volatile var port: Int = 8080
        @Volatile var passwordRequired: Boolean = false
        @Volatile var error: String? = null
    }

    companion object {
        const val SERVICE_TYPE = "_wififileshare._tcp"
        private const val NOTIF_ID = 1001
        private const val ACTION_STOP = "com.mhmdeve.fileserver.STOP"
        private const val EXTRA_ROOT_URI = "rootUri"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PASSWORD = "password"
        private const val EXTRA_PORT = "port"

        fun start(ctx: Context, rootUri: Uri, name: String, password: String, port: Int) {
            State.error = null
            val intent = Intent(ctx, ServerService::class.java).apply {
                putExtra(EXTRA_ROOT_URI, rootUri.toString())
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_PASSWORD, password)
                putExtra(EXTRA_PORT, port)
            }
            ContextCompat.startForegroundService(ctx, intent)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ServerService::class.java).setAction(ACTION_STOP))
        }
    }
}

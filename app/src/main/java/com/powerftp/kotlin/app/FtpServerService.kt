package com.powerftp.kotlin.app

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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.powerftp.kotlin.MainActivity
import com.powerftp.kotlin.R
import com.powerftp.kotlin.core.FtpServer
import com.powerftp.kotlin.core.NetworkAddresses
import com.powerftp.kotlin.core.ServeValidation
import com.powerftp.kotlin.core.TlsIdentityStore
import java.io.File
import java.util.concurrent.Executors

/**
 * Runs the built-in FTP/FTPS listener as a foreground service so Serve mode keeps
 * accepting uploads while the app is in the background. The service owns the listener;
 * its status is published through [ServerState].
 */
class FtpServerService : Service() {
    private val lock = Any()
    private var server: FtpServer? = null
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "PowerFTP serve service").apply { isDaemon = true }
    }
    @Volatile private var currentConfig: ServeConfig? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val config = ServeConfig(
            rootPath = intent.getStringExtra(EXTRA_ROOT).orEmpty(),
            username = intent.getStringExtra(EXTRA_USER).orEmpty(),
            password = intent.getStringExtra(EXTRA_PASSWORD).orEmpty(),
            port = intent.getIntExtra(EXTRA_PORT, 2121),
            useTls = intent.getBooleanExtra(EXTRA_TLS, true)
        )
        currentConfig = config
        startInForeground("Starting server on port ${config.port}…")
        executor.execute { startServer(config) }
        return START_NOT_STICKY
    }

    private fun startServer(config: ServeConfig) {
        synchronized(lock) {
            try {
                server?.stop()
                server = null
                if (!hasLocalNetworkAccess(this)) {
                    throw IllegalStateException("Allow Nearby devices access for PowerFTP to serve on your local network.")
                }
                val problem = ServeValidation.validate(
                    rootPath = config.rootPath,
                    username = config.username,
                    password = config.password,
                    port = config.port
                )
                if (problem != null) throw IllegalArgumentException(problem)
                val root = File(config.rootPath)
                val identity = if (config.useTls) {
                    TlsIdentityStore.loadOrCreate(File(filesDir, "serve-identity"))
                } else {
                    null
                }
                val newServer = FtpServer(
                    rootDirectory = root,
                    username = config.username,
                    password = config.password,
                    tls = identity,
                    onFileReceived = { file -> ServerState.fileReceived(file.name) },
                    onClientsChanged = { count ->
                        ServerState.clientsChanged(count)
                        updateNotification()
                    },
                    onTransfersChanged = { transfers -> ServerState.transfersChanged(transfers) }
                )
                newServer.start(config.port)
                server = newServer
                ServerState.running(config, NetworkAddresses.localIPv4Addresses())
                updateNotification()
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Could not start the FTP server."
                ServerState.failed(message)
                try { server?.stop() } catch (_: Exception) {}
                server = null
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private fun startInForeground(text: String) {
        val notification = buildNotification(text)
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (_: Exception) {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    private fun updateNotification() {
        val status = ServerState.status.value
        if (status.phase != "running") return
        val protocol = if (status.useTls) "FTPS" else "FTP"
        val address = status.addresses.firstOrNull() ?: "127.0.0.1"
        val clients = if (status.clients == 1) "1 client" else "${status.clients} clients"
        val text = "$protocol active on port ${status.port} • $clients • $address"
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(text: String): Notification {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("PowerFTP Serve")
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "PowerFTP Serve",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows while the built-in FTP/FTPS server is running."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        val wasActive: Boolean
        synchronized(lock) {
            wasActive = ServerState.status.value.active
            try { server?.stop() } catch (_: Exception) {}
            server = null
        }
        if (wasActive) ServerState.stopped()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.powerftp.kotlin.action.START_SERVE"
        const val ACTION_STOP = "com.powerftp.kotlin.action.STOP_SERVE"
        private const val EXTRA_ROOT = "root"
        private const val EXTRA_USER = "user"
        private const val EXTRA_PASSWORD = "password"
        private const val EXTRA_PORT = "port"
        private const val EXTRA_TLS = "tls"
        private const val CHANNEL_ID = "powerftp_serve"
        private const val NOTIFICATION_ID = 2121

        fun start(context: Context, config: ServeConfig) {
            ServerState.starting(config)
            val intent = Intent(context, FtpServerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ROOT, config.rootPath)
                putExtra(EXTRA_USER, config.username)
                putExtra(EXTRA_PASSWORD, config.password)
                putExtra(EXTRA_PORT, config.port)
                putExtra(EXTRA_TLS, config.useTls)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, FtpServerService::class.java))
            } catch (_: Exception) {
            }
            ServerState.stopped()
        }
    }
}

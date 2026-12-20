package com.plazamayor.qrview.core.data.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.plazamayor.qrview.MainActivity
import com.plazamayor.qrview.QrViewApplication
import com.plazamayor.qrview.R
import com.plazamayor.qrview.core.domain.port.DeviceHealthSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PaymentMonitorForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Log.i(TAG, "Red disponible en el celular; vaciando cola pendiente...")
            serviceScope.launch {
                withShortWakeLock("QrViewPlazaMayor:NetworkFlush") {
                    val container = (applicationContext as QrViewApplication).container
                    val config = container.storeConfigRepository.getCurrentConfig()
                    if (config.syncEnabled && config.isBackendConfigured) {
                        container.paymentOutboxCoordinator.flushPending(enqueueWorkOnFailure = true)
                        container.backendGateway.sendDiagnosticLog(
                            config = config,
                            level = "info",
                            code = "NETWORK_RESTORED",
                            message = "Conectividad restaurada en el celular (${readNetworkType()})."
                        )
                        sendSingleHeartbeat()
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            Log.w(TAG, "Red perdida en el celular")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildPersistentNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        registerNetworkObserver()

        if (!_isRunning.value) {
            _isRunning.value = true
            startHeartbeatLoop()
        }

        return START_STICKY
    }

    private fun registerNetworkObserver() {
        if (networkCallbackRegistered) return
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }.onFailure {
            Log.w(TAG, "No se pudo registrar NetworkCallback: ${it.message}")
        }
    }

    private fun unregisterNetworkObserver() {
        if (!networkCallbackRegistered) return
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm.unregisterNetworkCallback(networkCallback)
        }
        networkCallbackRegistered = false
    }

    private fun startHeartbeatLoop() {
        serviceScope.launch {
            while (isActive) {
                runCatching {
                    withShortWakeLock("QrViewPlazaMayor:HeartbeatTick") {
                        attemptListenerRebindIfNeeded()
                        val container = (applicationContext as QrViewApplication).container
                        container.paymentOutboxCoordinator.flushPending(enqueueWorkOnFailure = true)
                        sendSingleHeartbeat()
                    }
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private suspend fun withShortWakeLock(tag: String, block: suspend () -> Unit) {
        val wakeLock = runCatching {
            getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
                ?.apply {
                    setReferenceCounted(false)
                    acquire(TICK_WAKE_LOCK_TIMEOUT_MS)
                }
        }.getOrNull()
        try {
            block()
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    private fun attemptListenerRebindIfNeeded() {
        if (BankNotificationListenerService.isConnected.value) return
        if (!NotificationPermissionHelper.isNotificationAccessGranted(this)) return
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(this, BankNotificationListenerService::class.java)
            )
            Log.w(TAG, "Solicitado requestRebind() de BankNotificationListenerService")
        }
    }

    private suspend fun sendSingleHeartbeat() {
        val container = (applicationContext as QrViewApplication).container
        val config = container.storeConfigRepository.getCurrentConfig()
        if (!config.syncEnabled || !config.isBackendConfigured) return

        val pendingCount = container.paymentRepository.getPendingCaptures().size
        val (batteryPercent, isCharging) = readBatteryState()
        val snapshot = DeviceHealthSnapshot(
            branchId = config.branchId,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            notificationListenerConnected = BankNotificationListenerService.isConnected.value,
            pendingOutboxCount = pendingCount,
            timestampMillis = System.currentTimeMillis(),
            networkType = readNetworkType(),
            lastSyncError = container.paymentOutboxCoordinator.lastSyncError
        )
        container.backendGateway.sendHeartbeat(config, snapshot)
    }

    private fun readNetworkType(): String {
        return runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            val active = cm.activeNetwork ?: return "NONE"
            val caps = cm.getNetworkCapabilities(active) ?: return "NONE"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                else -> "OTHER"
            }
        }.getOrDefault("UNKNOWN")
    }

    private fun readBatteryState(): Pair<Int, Boolean> {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return percent to charging
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Monitor de Pagos QR",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantiene activa la escucha de notificaciones BCP/Yape y el envío al servidor."
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildPersistentNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("QR View Plaza Mayor activo")
            .setContentText("Escuchando pagos QR de Yape Bolivia")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .build()
    }

    override fun onDestroy() {
        unregisterNetworkObserver()
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "QrViewMonitorService"
        private const val CHANNEL_ID = "qr_view_monitor_channel"
        private const val NOTIFICATION_ID = 1001
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
        private const val TICK_WAKE_LOCK_TIMEOUT_MS = 15_000L
        private const val ACTION_START = "com.plazamayor.qrview.action.START_MONITOR"
        private const val ACTION_STOP = "com.plazamayor.qrview.action.STOP_MONITOR"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, PaymentMonitorForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, PaymentMonitorForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}

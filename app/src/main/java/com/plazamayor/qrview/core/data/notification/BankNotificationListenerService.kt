package com.plazamayor.qrview.core.data.notification

import android.app.Notification
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.plazamayor.qrview.QrViewApplication
import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.parser.RawNotificationPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BankNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        Log.i(TAG, "NotificationListenerService conectado")
        // Si el teléfono reinició, re-arranca automáticamente el monitor 24/7 si aún no corre
        if (!PaymentMonitorForegroundService.isRunning.value) {
            runCatching { PaymentMonitorForegroundService.start(applicationContext) }
                .onFailure { Log.w(TAG, "No se pudo auto-iniciar monitor 24/7: ${it.message}") }
        }
        reportRemoteLog("info", "LISTENER_CONNECTED", "Escucha de notificaciones Android conectada.")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        Log.w(TAG, "NotificationListenerService desconectado")
        reportRemoteLog("error", "LISTENER_DISCONNECTED", "Escucha de notificaciones Android desconectada.")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val sourcePackage = sbn.packageName ?: return
        if (sourcePackage == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (isOngoing) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it.toString().trim() }
            .orEmpty()
        val body = listOf(bigText, normalText, textLines)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .maxByOrNull { it.length }
            .orEmpty()

        if (title.isBlank() && body.isBlank()) return

        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        // Adquirimos WakeLock ANTES de lanzar la corrutina para que Doze no duerma el CPU
        // en el instante en que onNotificationPosted() retorna.
        val wakeLock = runCatching {
            getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QrViewPlazaMayor:PaymentPush")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(PUSH_WAKE_LOCK_TIMEOUT_MS)
                }
        }.getOrNull()

        try {
            serviceScope.launch {
                try {
                    val container = (applicationContext as QrViewApplication).container
                    val config = container.storeConfigRepository.getCurrentConfig()

                    // Filtro estricto: solo procesamos notificaciones de Yape (paquetes permitidos)
                    if (sourcePackage !in config.allowedPackages) return@launch

                    if (isGroupSummary) {
                        Log.d(TAG, "Ignorando resumen agrupado $sourcePackage: $title")
                        if (config.syncEnabled && config.isBackendConfigured) {
                            container.backendGateway.sendDiagnosticLog(
                                config = config,
                                level = "info",
                                code = "YAPE_GROUP_SUMMARY_SKIPPED",
                                message = "Resumen agrupado ignorado ($sourcePackage): title='${title.take(40)}'"
                            )
                        }
                        return@launch
                    }

                    val capture = container.paymentParser.parse(
                        RawNotificationPayload(
                            sourcePackage = sourcePackage,
                            title = title,
                            body = body,
                            postedAtMillis = postedAt
                        )
                    )

                    // Descarta notificaciones promocionales o sin monto válido, pero deja log para diagnóstico
                    if (capture.parseStatus != ParseStatus.PARSED || capture.amount == null) {
                        Log.w(TAG, "Notificación Yape no parseada: title='$title', body='${body.take(80)}'")
                        if (config.syncEnabled && config.isBackendConfigured) {
                            container.backendGateway.sendDiagnosticLog(
                                config = config,
                                level = "warn",
                                code = "YAPE_IGNORED",
                                message = "Notificación de $sourcePackage sin monto/formato reconocido: title='${title.take(50)}' body='${body.take(90)}'"
                            )
                        }
                        return@launch
                    }

                    val insertedId = container.paymentRepository.saveIfNew(capture) ?: return@launch

                    if (config.bellSoundEnabled) {
                        container.paymentSoundPlayer.playPaymentBell()
                    }

                    if (!config.syncEnabled || !config.isBackendConfigured) return@launch

                    container.paymentOutboxCoordinator.pushImmediatelyOrEnqueue(insertedId, capture)
                } finally {
                    releaseWakeLockSafely(wakeLock)
                }
            }
        } catch (t: Throwable) {
            releaseWakeLockSafely(wakeLock)
            throw t
        }
    }

    private fun releaseWakeLockSafely(wakeLock: PowerManager.WakeLock?) {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock.release()
        }
    }

    private fun reportRemoteLog(level: String, code: String, message: String) {
        serviceScope.launch {
            runCatching {
                val container = (applicationContext as QrViewApplication).container
                val config = container.storeConfigRepository.getCurrentConfig()
                if (config.syncEnabled && config.isBackendConfigured) {
                    container.backendGateway.sendDiagnosticLog(config, level, code, message)
                }
            }
        }
    }

    override fun onDestroy() {
        _isConnected.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "QrViewListener"
        private const val PUSH_WAKE_LOCK_TIMEOUT_MS = 20_000L
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}

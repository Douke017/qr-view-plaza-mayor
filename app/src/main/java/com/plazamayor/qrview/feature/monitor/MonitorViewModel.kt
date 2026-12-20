package com.plazamayor.qrview.feature.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.plazamayor.qrview.core.data.sync.OutboxSyncScheduler
import com.plazamayor.qrview.core.domain.model.SyncStatus
import com.plazamayor.qrview.core.domain.port.BackendGateway
import com.plazamayor.qrview.core.domain.port.GatewayResult
import com.plazamayor.qrview.core.domain.port.PaymentRepository
import com.plazamayor.qrview.core.domain.port.PaymentSoundPlayer
import com.plazamayor.qrview.core.domain.port.StoreConfigRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

class MonitorViewModel(
    private val paymentRepository: PaymentRepository,
    private val storeConfigRepository: StoreConfigRepository,
    private val backendGateway: BackendGateway,
    private val outboxSyncScheduler: OutboxSyncScheduler,
    private val paymentSoundPlayer: PaymentSoundPlayer,
    listenerConnectedFlow: StateFlow<Boolean>,
    foregroundRunningFlow: StateFlow<Boolean>,
    private val startOfTodayMillis: () -> Long = ::computeStartOfTodayMillis
) : ViewModel() {

    private data class LocalUiFlags(
        val notificationPermissionGranted: Boolean = false,
        val ignoringBatteryOptimizations: Boolean = false,
        val settingsSheetOpen: Boolean = false,
        val userMessage: String? = null
    )

    private val localFlags = MutableStateFlow(LocalUiFlags())

    init {
        viewModelScope.launch {
            val config = storeConfigRepository.getCurrentConfig()
            paymentRepository.deleteIrrelevantCaptures(config.allowedPackages)
        }
    }

    private val statusFlow = combine(
        listenerConnectedFlow,
        foregroundRunningFlow,
        localFlags
    ) { listenerConnected, foregroundRunning, flags ->
        Triple(listenerConnected, foregroundRunning, flags)
    }

    val uiState: StateFlow<MonitorUiState> = combine(
        paymentRepository.observeCaptures(),
        paymentRepository.observePendingCount(),
        storeConfigRepository.observeConfig(),
        statusFlow
    ) { captures, pendingCount, config, (listenerConnected, foregroundRunning, flags) ->
        val dayStart = startOfTodayMillis()
        val todayPayments = captures.filter { it.capturedAtMillis >= dayStart }
        val todayTotal = todayPayments.sumOf { if (it.currency == "BOB") (it.amount ?: 0.0) else 0.0 }

        MonitorUiState(
            captures = captures,
            todayCount = todayPayments.size,
            todayTotalBob = todayTotal,
            pendingOutboxCount = pendingCount,
            config = config,
            isNotificationPermissionGranted = flags.notificationPermissionGranted,
            isListenerConnected = listenerConnected,
            isForegroundServiceRunning = foregroundRunning,
            isIgnoringBatteryOptimizations = flags.ignoringBatteryOptimizations,
            isSettingsSheetOpen = flags.settingsSheetOpen,
            userMessage = flags.userMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MonitorUiState()
    )

    fun onPermissionStatusRefreshed(
        notificationPermissionGranted: Boolean,
        ignoringBatteryOptimizations: Boolean
    ) {
        localFlags.update {
            it.copy(
                notificationPermissionGranted = notificationPermissionGranted,
                ignoringBatteryOptimizations = ignoringBatteryOptimizations
            )
        }
    }

    fun onToggleBellSound(enabled: Boolean) {
        viewModelScope.launch {
            storeConfigRepository.setBellSoundEnabled(enabled)
            if (enabled) {
                paymentSoundPlayer.playPaymentBell()
                showMessage("Sonido de campana activado")
            } else {
                showMessage("Sonido de campana silenciado")
            }
        }
    }

    fun onToggleSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            storeConfigRepository.setSyncEnabled(enabled)
            if (enabled) {
                val config = storeConfigRepository.getCurrentConfig()
                if (config.isBackendConfigured) {
                    syncPendingNow(showIdleMessage = false)
                    showMessage("Envío automático activado")
                } else {
                    showMessage("Envío automático activado (falta configurar URL)")
                }
            } else {
                showMessage("Envío automático pausado")
            }
        }
    }

    fun onAllowPackage(packageName: String) {
        viewModelScope.launch {
            storeConfigRepository.addAllowedPackage(packageName)
            showMessage("Paquete agregado: ${packageName.trim()}")
        }
    }

    fun onRemovePackage(packageName: String) {
        viewModelScope.launch {
            storeConfigRepository.removeAllowedPackage(packageName)
            val updated = storeConfigRepository.getCurrentConfig()
            paymentRepository.deleteIrrelevantCaptures(updated.allowedPackages)
            showMessage("Paquete quitado: $packageName")
        }
    }

    fun onSaveBackendSettings(
        backendBaseUrl: String,
        branchId: String,
        apiKey: String
    ) {
        viewModelScope.launch {
            val normalizedUrl = normalizeUrl(backendBaseUrl)
            val enableSync = normalizedUrl.isNotBlank()
            storeConfigRepository.updateBackendSettings(
                backendBaseUrl = normalizedUrl,
                branchId = branchId.ifBlank { "sucursal-principal" },
                apiKey = apiKey,
                syncEnabled = enableSync
            )
            localFlags.update {
                it.copy(settingsSheetOpen = false)
            }
            if (enableSync) {
                syncPendingNow(showIdleMessage = true, idleMessage = "Servidor guardado y conectado")
            } else {
                showMessage("Configuración guardada (sin URL de servidor)")
            }
        }
    }

    fun onRetryOutboxSync() {
        viewModelScope.launch {
            val config = storeConfigRepository.getCurrentConfig()
            if (!config.isBackendConfigured) {
                showMessage("Configura primero la URL del backend en Ajustes")
                return@launch
            }
            if (!config.syncEnabled) {
                storeConfigRepository.setSyncEnabled(true)
            }
            syncPendingNow(showIdleMessage = true, idleMessage = "Todo sincronizado con el servidor")
        }
    }

    private suspend fun syncPendingNow(
        showIdleMessage: Boolean,
        idleMessage: String = "Todo sincronizado"
    ) {
        val config = storeConfigRepository.getCurrentConfig()
        if (!config.isBackendConfigured) return

        val pending = paymentRepository.getPendingCaptures()
        if (pending.isEmpty()) {
            if (showIdleMessage) showMessage(idleMessage)
            return
        }

        var syncedCount = 0
        var lastError: String? = null
        var hasRetryableFailure = false

        for (capture in pending) {
            when (val result = backendGateway.sendPaymentCapture(config, capture)) {
                GatewayResult.Success -> {
                    syncedCount++
                    paymentRepository.updateSyncState(
                        id = capture.id,
                        status = SyncStatus.SYNCED,
                        attempts = capture.syncAttempts + 1,
                        lastError = null
                    )
                }

                is GatewayResult.Failure -> {
                    lastError = result.reason
                    if (result.retryable) hasRetryableFailure = true
                    paymentRepository.updateSyncState(
                        id = capture.id,
                        status = SyncStatus.FAILED,
                        attempts = capture.syncAttempts + 1,
                        lastError = result.reason
                    )
                }
            }
        }

        if (hasRetryableFailure) {
            outboxSyncScheduler.enqueueImmediateSync()
        }

        when {
            lastError == null -> showMessage("$syncedCount pago(s) enviado(s) al servidor")
            syncedCount > 0 -> showMessage("$syncedCount enviado(s), error en otros: $lastError")
            else -> showMessage("Error al enviar al servidor: $lastError")
        }
    }

    fun onClearCaptures() {
        viewModelScope.launch {
            paymentRepository.clearAll()
            showMessage("Historial local limpiado")
        }
    }

    fun onOpenSettings() {
        localFlags.update { it.copy(settingsSheetOpen = true) }
    }

    fun onDismissSettings() {
        localFlags.update { it.copy(settingsSheetOpen = false) }
    }

    fun onMessageShown() {
        localFlags.update { it.copy(userMessage = null) }
    }

    private fun showMessage(message: String) {
        localFlags.update { it.copy(userMessage = message) }
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    companion object {
        private fun computeStartOfTodayMillis(): Long {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }

        fun provideFactory(
            paymentRepository: PaymentRepository,
            storeConfigRepository: StoreConfigRepository,
            backendGateway: BackendGateway,
            outboxSyncScheduler: OutboxSyncScheduler,
            paymentSoundPlayer: PaymentSoundPlayer,
            listenerConnectedFlow: StateFlow<Boolean>,
            foregroundRunningFlow: StateFlow<Boolean>
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MonitorViewModel(
                    paymentRepository = paymentRepository,
                    storeConfigRepository = storeConfigRepository,
                    backendGateway = backendGateway,
                    outboxSyncScheduler = outboxSyncScheduler,
                    paymentSoundPlayer = paymentSoundPlayer,
                    listenerConnectedFlow = listenerConnectedFlow,
                    foregroundRunningFlow = foregroundRunningFlow
                ) as T
            }
        }
    }
}

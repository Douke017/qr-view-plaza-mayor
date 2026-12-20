package com.plazamayor.qrview.core.domain.port

import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.StoreConfig

data class DeviceHealthSnapshot(
    val branchId: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val notificationListenerConnected: Boolean,
    val pendingOutboxCount: Int,
    val timestampMillis: Long,
    val networkType: String = "UNKNOWN",
    val lastSyncError: String? = null
)

sealed interface GatewayResult {
    data object Success : GatewayResult
    data class Failure(val reason: String, val retryable: Boolean = true) : GatewayResult
}

interface BackendGateway {
    suspend fun sendPaymentCapture(config: StoreConfig, capture: PaymentCapture): GatewayResult
    suspend fun sendHeartbeat(config: StoreConfig, health: DeviceHealthSnapshot): GatewayResult
    suspend fun sendDiagnosticLog(
        config: StoreConfig,
        level: String,
        code: String,
        message: String
    ): GatewayResult = GatewayResult.Success
}

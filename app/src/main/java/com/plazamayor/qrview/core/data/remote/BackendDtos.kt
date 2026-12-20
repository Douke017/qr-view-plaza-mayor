package com.plazamayor.qrview.core.data.remote

import kotlinx.serialization.Serializable

/**
 * Contrato JSON para POST {backendBaseUrl}/api/v1/payments/push
 * El backend recibe este evento con idempotencyKey, lo persiste
 * y lo emite de inmediato por SSE a las pantallas de la sucursal.
 */
@Serializable
data class PushPaymentEventRequest(
    val idempotencyKey: String,
    val branchId: String,
    val sourcePackage: String,
    val channel: String,
    val parseStatus: String,
    val amount: Double? = null,
    val currency: String,
    val senderName: String? = null,
    val referenceCode: String? = null,
    val rawTitle: String,
    val rawText: String,
    val capturedAtMillis: Long
)

/**
 * Contrato JSON para POST {backendBaseUrl}/api/v1/devices/heartbeat
 * Permite a la pantalla externa mostrar alertas si el celular pierde Wi-Fi, batería o falla al sincronizar.
 */
@Serializable
data class DeviceHeartbeatRequest(
    val branchId: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val notificationListenerConnected: Boolean,
    val pendingOutboxCount: Int,
    val timestampMillis: Long,
    val networkType: String = "UNKNOWN",
    val lastSyncError: String? = null
)

@Serializable
data class DeviceDiagnosticLogRequest(
    val branchId: String,
    val level: String,
    val code: String,
    val message: String
)

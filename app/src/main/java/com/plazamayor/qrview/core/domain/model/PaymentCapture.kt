package com.plazamayor.qrview.core.domain.model

enum class PaymentChannel {
    BCP_BOLIVIA,
    YAPE_BOLIVIA,
    UNKNOWN
}

enum class ParseStatus {
    PARSED,
    UNRECOGNIZED
}

enum class SyncStatus {
    PENDING,
    SYNCED,
    FAILED
}

data class PaymentCapture(
    val id: Long = 0L,
    val idempotencyKey: String,
    val sourcePackage: String,
    val channel: PaymentChannel,
    val rawTitle: String,
    val rawText: String,
    val amount: Double?,
    val currency: String,
    val senderName: String?,
    val referenceCode: String?,
    val parseStatus: ParseStatus,
    val syncStatus: SyncStatus,
    val syncAttempts: Int = 0,
    val lastSyncError: String? = null,
    val capturedAtMillis: Long
)

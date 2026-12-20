package com.plazamayor.qrview.core.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.PaymentChannel
import com.plazamayor.qrview.core.domain.model.SyncStatus

@Entity(
    tableName = "payment_captures",
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["syncStatus"]),
        Index(value = ["capturedAtMillis"])
    ]
)
data class PaymentCaptureEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val idempotencyKey: String,
    val sourcePackage: String,
    val channel: String,
    val rawTitle: String,
    val rawText: String,
    val amount: Double?,
    val currency: String,
    val senderName: String?,
    val referenceCode: String?,
    val parseStatus: String,
    val syncStatus: String,
    val syncAttempts: Int,
    val lastSyncError: String?,
    val capturedAtMillis: Long
)

fun PaymentCaptureEntity.toDomain(): PaymentCapture = PaymentCapture(
    id = id,
    idempotencyKey = idempotencyKey,
    sourcePackage = sourcePackage,
    channel = runCatching { PaymentChannel.valueOf(channel) }.getOrDefault(PaymentChannel.UNKNOWN),
    rawTitle = rawTitle,
    rawText = rawText,
    amount = amount,
    currency = currency,
    senderName = senderName,
    referenceCode = referenceCode,
    parseStatus = runCatching { ParseStatus.valueOf(parseStatus) }.getOrDefault(ParseStatus.UNRECOGNIZED),
    syncStatus = runCatching { SyncStatus.valueOf(syncStatus) }.getOrDefault(SyncStatus.PENDING),
    syncAttempts = syncAttempts,
    lastSyncError = lastSyncError,
    capturedAtMillis = capturedAtMillis
)

fun PaymentCapture.toEntity(): PaymentCaptureEntity = PaymentCaptureEntity(
    id = id,
    idempotencyKey = idempotencyKey,
    sourcePackage = sourcePackage,
    channel = channel.name,
    rawTitle = rawTitle,
    rawText = rawText,
    amount = amount,
    currency = currency,
    senderName = senderName,
    referenceCode = referenceCode,
    parseStatus = parseStatus.name,
    syncStatus = syncStatus.name,
    syncAttempts = syncAttempts,
    lastSyncError = lastSyncError,
    capturedAtMillis = capturedAtMillis
)

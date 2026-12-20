package com.plazamayor.qrview.core.domain.port

import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow

interface PaymentRepository {
    fun observeCaptures(): Flow<List<PaymentCapture>>
    fun observePendingCount(): Flow<Int>
    suspend fun saveIfNew(capture: PaymentCapture): Long?
    suspend fun getPendingCaptures(): List<PaymentCapture>
    suspend fun updateSyncState(
        id: Long,
        status: SyncStatus,
        attempts: Int,
        lastError: String?
    )
    suspend fun deleteIrrelevantCaptures(allowedPackages: Set<String>)
    suspend fun clearAll()
}

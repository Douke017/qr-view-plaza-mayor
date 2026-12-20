package com.plazamayor.qrview.core.data.repository

import com.plazamayor.qrview.core.data.local.PaymentCaptureDao
import com.plazamayor.qrview.core.data.local.toDomain
import com.plazamayor.qrview.core.data.local.toEntity
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.SyncStatus
import com.plazamayor.qrview.core.domain.port.PaymentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DefaultPaymentRepository(
    private val dao: PaymentCaptureDao
) : PaymentRepository {

    override fun observeCaptures(): Flow<List<PaymentCapture>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    override suspend fun saveIfNew(capture: PaymentCapture): Long? {
        val insertedId = dao.insertIgnore(capture.toEntity())
        return insertedId.takeIf { it != -1L }
    }

    override suspend fun getPendingCaptures(): List<PaymentCapture> =
        dao.getUnsynced().map { it.toDomain() }

    override suspend fun updateSyncState(
        id: Long,
        status: SyncStatus,
        attempts: Int,
        lastError: String?
    ) {
        dao.updateSyncState(
            id = id,
            status = status.name,
            attempts = attempts,
            lastError = lastError
        )
    }

    override suspend fun deleteIrrelevantCaptures(allowedPackages: Set<String>) {
        if (allowedPackages.isEmpty()) {
            dao.deleteUnparsed()
        } else {
            dao.deleteIrrelevant(allowedPackages.toList())
        }
    }

    override suspend fun clearAll() {
        dao.clearAll()
    }
}

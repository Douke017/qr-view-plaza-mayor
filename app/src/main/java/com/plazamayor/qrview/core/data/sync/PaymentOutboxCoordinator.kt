package com.plazamayor.qrview.core.data.sync

import android.util.Log
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.SyncStatus
import com.plazamayor.qrview.core.domain.port.BackendGateway
import com.plazamayor.qrview.core.domain.port.GatewayResult
import com.plazamayor.qrview.core.domain.port.PaymentRepository
import com.plazamayor.qrview.core.domain.port.StoreConfigRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializa todos los envíos al servidor (push inmediato, flush del ForegroundService y WorkManager)
 * bajo un único Mutex para evitar envíos duplicados o sobrescrituras de estado SYNCED -> FAILED.
 */
class PaymentOutboxCoordinator(
    private val storeConfigRepository: StoreConfigRepository,
    private val paymentRepository: PaymentRepository,
    private val backendGateway: BackendGateway,
    private val outboxSyncScheduler: OutboxSyncScheduler
) {

    private val syncMutex = Mutex()

    @Volatile
    var lastSyncError: String? = null
        private set

    suspend fun pushImmediatelyOrEnqueue(captureId: Long, capture: PaymentCapture) {
        syncMutex.withLock {
            val config = storeConfigRepository.getCurrentConfig()
            if (!config.syncEnabled || !config.isBackendConfigured) return

            val stillPending = paymentRepository.getPendingCaptures().any { it.id == captureId }
            if (!stillPending) return

            when (val result = backendGateway.sendPaymentCapture(config, capture)) {
                GatewayResult.Success -> {
                    paymentRepository.updateSyncState(
                        id = captureId,
                        status = SyncStatus.SYNCED,
                        attempts = capture.syncAttempts + 1,
                        lastError = null
                    )
                    lastSyncError = null
                    Log.i(TAG, "Pago enviado inmediatamente: ${capture.currency} ${capture.amount}")
                }

                is GatewayResult.Failure -> {
                    lastSyncError = result.reason
                    paymentRepository.updateSyncState(
                        id = captureId,
                        status = SyncStatus.FAILED,
                        attempts = capture.syncAttempts + 1,
                        lastError = result.reason
                    )
                    Log.e(TAG, "Fallo envío directo (${result.reason}); delegando a Outbox/WorkManager")
                    if (result.retryable) {
                        outboxSyncScheduler.enqueueImmediateSync()
                    }
                }
            }
        }
    }

    /**
     * Reintenta todos los pagos pendientes en orden.
     * @return true si quedó al menos un fallo reintentable.
     */
    suspend fun flushPending(enqueueWorkOnFailure: Boolean = false): Boolean {
        return syncMutex.withLock {
            val config = storeConfigRepository.getCurrentConfig()
            if (!config.syncEnabled || !config.isBackendConfigured) return@withLock false

            val pending = paymentRepository.getPendingCaptures()
            if (pending.isEmpty()) {
                lastSyncError = null
                return@withLock false
            }

            var hasRetryableFailure = false
            var latestFailure: String? = null

            for (capture in pending) {
                when (val result = backendGateway.sendPaymentCapture(config, capture)) {
                    GatewayResult.Success -> {
                        paymentRepository.updateSyncState(
                            id = capture.id,
                            status = SyncStatus.SYNCED,
                            attempts = capture.syncAttempts + 1,
                            lastError = null
                        )
                    }

                    is GatewayResult.Failure -> {
                        latestFailure = result.reason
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

            lastSyncError = latestFailure
            if (hasRetryableFailure && enqueueWorkOnFailure) {
                outboxSyncScheduler.enqueueImmediateSync()
            }
            hasRetryableFailure
        }
    }

    private companion object {
        const val TAG = "QrViewOutboxCoord"
    }
}

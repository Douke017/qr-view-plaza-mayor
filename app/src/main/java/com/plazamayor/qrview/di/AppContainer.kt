package com.plazamayor.qrview.di

import android.content.Context
import com.plazamayor.qrview.core.data.audio.AndroidBellSoundPlayer
import com.plazamayor.qrview.core.data.local.QrViewDatabase
import com.plazamayor.qrview.core.data.local.StoreConfigDataStore
import com.plazamayor.qrview.core.data.remote.KtorBackendGateway
import com.plazamayor.qrview.core.data.repository.DefaultPaymentRepository
import com.plazamayor.qrview.core.data.sync.OutboxSyncScheduler
import com.plazamayor.qrview.core.data.sync.PaymentOutboxCoordinator
import com.plazamayor.qrview.core.data.sync.WorkManagerOutboxSyncScheduler
import com.plazamayor.qrview.core.domain.parser.BcpYapePaymentParser
import com.plazamayor.qrview.core.domain.port.BackendGateway
import com.plazamayor.qrview.core.domain.port.PaymentRepository
import com.plazamayor.qrview.core.domain.port.PaymentSoundPlayer
import com.plazamayor.qrview.core.domain.port.StoreConfigRepository

/**
 * Contenedor de Inyección de Dependencias manual (Composition Root).
 * Mantiene el grafo explícito, rápido de compilar y 100% desacoplado de frameworks pesados.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    private val database: QrViewDatabase by lazy {
        QrViewDatabase.create(appContext)
    }

    val paymentParser: BcpYapePaymentParser by lazy {
        BcpYapePaymentParser()
    }

    val paymentRepository: PaymentRepository by lazy {
        DefaultPaymentRepository(database.paymentCaptureDao())
    }

    val storeConfigRepository: StoreConfigRepository by lazy {
        StoreConfigDataStore(appContext)
    }

    val backendGateway: BackendGateway by lazy {
        KtorBackendGateway()
    }

    val outboxSyncScheduler: OutboxSyncScheduler by lazy {
        WorkManagerOutboxSyncScheduler(appContext)
    }

    val paymentOutboxCoordinator: PaymentOutboxCoordinator by lazy {
        PaymentOutboxCoordinator(
            storeConfigRepository = storeConfigRepository,
            paymentRepository = paymentRepository,
            backendGateway = backendGateway,
            outboxSyncScheduler = outboxSyncScheduler
        )
    }

    val paymentSoundPlayer: PaymentSoundPlayer by lazy {
        AndroidBellSoundPlayer()
    }
}

package com.plazamayor.qrview.feature.monitor

import com.plazamayor.qrview.core.data.sync.OutboxSyncScheduler
import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.PaymentChannel
import com.plazamayor.qrview.core.domain.model.StoreConfig
import com.plazamayor.qrview.core.domain.model.SyncStatus
import com.plazamayor.qrview.core.domain.port.BackendGateway
import com.plazamayor.qrview.core.domain.port.DeviceHealthSnapshot
import com.plazamayor.qrview.core.domain.port.GatewayResult
import com.plazamayor.qrview.core.domain.port.PaymentRepository
import com.plazamayor.qrview.core.domain.port.PaymentSoundPlayer
import com.plazamayor.qrview.core.domain.port.StoreConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MonitorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `al iniciar limpia notificaciones irrelevantes y calcula totales del dia sin limite de 100`() = runTest {
        val dayStart = 1_765_000_000_000L
        val fakeRepo = FakePaymentRepository(
            initial = listOf(
                sampleCapture(
                    id = 1L,
                    pkg = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                    amount = 80.50,
                    parseStatus = ParseStatus.PARSED,
                    capturedAt = dayStart + 5_000L
                ),
                sampleCapture(
                    id = 2L,
                    pkg = "com.whatsapp",
                    amount = null,
                    parseStatus = ParseStatus.UNRECOGNIZED,
                    capturedAt = dayStart + 6_000L
                ),
                sampleCapture(
                    id = 3L,
                    pkg = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                    amount = 40.00,
                    parseStatus = ParseStatus.PARSED,
                    capturedAt = dayStart - 10_000L
                )
            )
        )
        val viewModel = MonitorViewModel(
            paymentRepository = fakeRepo,
            storeConfigRepository = FakeStoreConfigRepository(),
            backendGateway = FakeBackendGateway(),
            outboxSyncScheduler = FakeOutboxSyncScheduler(),
            paymentSoundPlayer = FakePaymentSoundPlayer(),
            listenerConnectedFlow = MutableStateFlow(true),
            foregroundRunningFlow = MutableStateFlow(true),
            startOfTodayMillis = { dayStart }
        )

        val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.captures.size)
        assertEquals(1, state.todayCount)
        assertEquals(80.50, state.todayTotalBob, 0.001)

        collectorJob.cancel()
    }

    @Test
    fun `activar y silenciar sonido de campana persiste configuracion y suena al activar`() = runTest {
        val fakeSound = FakePaymentSoundPlayer()
        val viewModel = MonitorViewModel(
            paymentRepository = FakePaymentRepository(),
            storeConfigRepository = FakeStoreConfigRepository(StoreConfig(bellSoundEnabled = true)),
            backendGateway = FakeBackendGateway(),
            outboxSyncScheduler = FakeOutboxSyncScheduler(),
            paymentSoundPlayer = fakeSound,
            listenerConnectedFlow = MutableStateFlow(true),
            foregroundRunningFlow = MutableStateFlow(true)
        )

        val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.onToggleBellSound(false)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.config.bellSoundEnabled)
        assertEquals(0, fakeSound.playedCount)

        viewModel.onToggleBellSound(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.config.bellSoundEnabled)
        assertEquals(1, fakeSound.playedCount)

        collectorJob.cancel()
    }

    @Test
    fun `guardar configuracion del backend habilita sync automaticamente y envia pagos pendientes de inmediato`() = runTest {
        val fakeRepo = FakePaymentRepository(
            initial = listOf(
                sampleCapture(
                    id = 1L,
                    pkg = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                    amount = 1.00,
                    parseStatus = ParseStatus.PARSED,
                    capturedAt = 1_765_000_005_000L
                )
            )
        )
        val fakeGateway = FakeBackendGateway(GatewayResult.Success)
        val viewModel = MonitorViewModel(
            paymentRepository = fakeRepo,
            storeConfigRepository = FakeStoreConfigRepository(),
            backendGateway = fakeGateway,
            outboxSyncScheduler = FakeOutboxSyncScheduler(),
            paymentSoundPlayer = FakePaymentSoundPlayer(),
            listenerConnectedFlow = MutableStateFlow(true),
            foregroundRunningFlow = MutableStateFlow(true)
        )

        val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.onOpenSettings()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSettingsSheetOpen)

        viewModel.onSaveBackendSettings(
            backendBaseUrl = "https://qr-plaza.herokuapp.com/",
            branchId = "sucursal-norte",
            apiKey = "secret-key"
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSettingsSheetOpen)
        assertTrue(state.config.syncEnabled)
        assertEquals("https://qr-plaza.herokuapp.com", state.config.backendBaseUrl)
        assertEquals("sucursal-norte", state.config.branchId)
        assertEquals(1, fakeGateway.sentPaymentsCount)
        assertEquals(SyncStatus.SYNCED, state.captures.first().syncStatus)

        collectorJob.cancel()
    }

    private fun sampleCapture(
        id: Long,
        pkg: String,
        amount: Double?,
        parseStatus: ParseStatus,
        capturedAt: Long
    ) = PaymentCapture(
        id = id,
        idempotencyKey = "key-$id",
        sourcePackage = pkg,
        channel = PaymentChannel.YAPE_BOLIVIA,
        rawTitle = "Recibiste un yapeo",
        rawText = "QR DE DOUGLAS FREDDY MENDE te envió Bs. 1.00",
        amount = amount,
        currency = "BOB",
        senderName = "DOUGLAS FREDDY MENDE",
        referenceCode = null,
        parseStatus = parseStatus,
        syncStatus = SyncStatus.PENDING,
        capturedAtMillis = capturedAt
    )

    private class FakePaymentRepository(
        initial: List<PaymentCapture> = emptyList()
    ) : PaymentRepository {
        private val items = MutableStateFlow(initial)
        private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

        override fun observeCaptures(): Flow<List<PaymentCapture>> = items

        override fun observePendingCount(): Flow<Int> =
            items.map { list -> list.count { it.syncStatus != SyncStatus.SYNCED } }

        override suspend fun saveIfNew(capture: PaymentCapture): Long? {
            if (items.value.any { it.idempotencyKey == capture.idempotencyKey }) return null
            val assignedId = nextId++
            items.update { listOf(capture.copy(id = assignedId)) + it }
            return assignedId
        }

        override suspend fun getPendingCaptures(): List<PaymentCapture> =
            items.value.filter { it.syncStatus != SyncStatus.SYNCED }

        override suspend fun updateSyncState(
            id: Long,
            status: SyncStatus,
            attempts: Int,
            lastError: String?
        ) {
            items.update { list ->
                list.map {
                    if (it.id == id) it.copy(syncStatus = status, syncAttempts = attempts, lastSyncError = lastError)
                    else it
                }
            }
        }

        override suspend fun deleteIrrelevantCaptures(allowedPackages: Set<String>) {
            items.update { list ->
                list.filter {
                    it.parseStatus == ParseStatus.PARSED &&
                        it.amount != null &&
                        it.sourcePackage in allowedPackages
                }
            }
        }

        override suspend fun clearAll() {
            items.value = emptyList()
        }
    }

    private class FakeStoreConfigRepository(
        initial: StoreConfig = StoreConfig()
    ) : StoreConfigRepository {
        private val configFlow = MutableStateFlow(initial)

        override fun observeConfig(): Flow<StoreConfig> = configFlow

        override suspend fun getCurrentConfig(): StoreConfig = configFlow.value

        override suspend fun updateBackendSettings(
            backendBaseUrl: String,
            branchId: String,
            apiKey: String,
            syncEnabled: Boolean
        ) {
            configFlow.update {
                it.copy(
                    backendBaseUrl = backendBaseUrl.trim().trimEnd('/'),
                    branchId = branchId.trim(),
                    apiKey = apiKey.trim(),
                    syncEnabled = syncEnabled
                )
            }
        }

        override suspend fun setBellSoundEnabled(enabled: Boolean) {
            configFlow.update { it.copy(bellSoundEnabled = enabled) }
        }

        override suspend fun setSyncEnabled(enabled: Boolean) {
            configFlow.update { it.copy(syncEnabled = enabled) }
        }

        override suspend fun addAllowedPackage(packageName: String) {
            configFlow.update { it.copy(allowedPackages = it.allowedPackages + packageName) }
        }

        override suspend fun removeAllowedPackage(packageName: String) {
            configFlow.update { it.copy(allowedPackages = it.allowedPackages - packageName) }
        }
    }

    private class FakeBackendGateway(
        private val nextResult: GatewayResult = GatewayResult.Success
    ) : BackendGateway {
        var sentPaymentsCount: Int = 0
            private set

        override suspend fun sendPaymentCapture(
            config: StoreConfig,
            capture: PaymentCapture
        ): GatewayResult {
            sentPaymentsCount++
            return nextResult
        }

        override suspend fun sendHeartbeat(
            config: StoreConfig,
            health: DeviceHealthSnapshot
        ): GatewayResult = nextResult
    }

    private class FakeOutboxSyncScheduler : OutboxSyncScheduler {
        var enqueuedCount: Int = 0
            private set

        override fun enqueueImmediateSync() {
            enqueuedCount++
        }
    }

    private class FakePaymentSoundPlayer : PaymentSoundPlayer {
        var playedCount: Int = 0
            private set

        override fun playPaymentBell() {
            playedCount++
        }
    }
}

package com.plazamayor.qrview.feature.monitor

import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.StoreConfig

data class MonitorUiState(
    val captures: List<PaymentCapture> = emptyList(),
    val todayCount: Int = 0,
    val todayTotalBob: Double = 0.0,
    val pendingOutboxCount: Int = 0,
    val config: StoreConfig = StoreConfig(),
    val isNotificationPermissionGranted: Boolean = false,
    val isListenerConnected: Boolean = false,
    val isForegroundServiceRunning: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val isSettingsSheetOpen: Boolean = false,
    val userMessage: String? = null
)

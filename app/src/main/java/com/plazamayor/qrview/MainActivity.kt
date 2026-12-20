package com.plazamayor.qrview

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.plazamayor.qrview.core.data.notification.BankNotificationListenerService
import com.plazamayor.qrview.core.data.notification.NotificationPermissionHelper
import com.plazamayor.qrview.core.data.notification.PaymentMonitorForegroundService
import com.plazamayor.qrview.core.designsystem.theme.QrViewPlazaMayorTheme
import com.plazamayor.qrview.feature.monitor.MonitorRoute
import com.plazamayor.qrview.feature.monitor.MonitorViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MonitorViewModel by viewModels {
        val container = (application as QrViewApplication).container
        MonitorViewModel.provideFactory(
            paymentRepository = container.paymentRepository,
            storeConfigRepository = container.storeConfigRepository,
            backendGateway = container.backendGateway,
            outboxSyncScheduler = container.outboxSyncScheduler,
            paymentSoundPlayer = container.paymentSoundPlayer,
            listenerConnectedFlow = BankNotificationListenerService.isConnected,
            foregroundRunningFlow = PaymentMonitorForegroundService.isRunning
        )
    }

    private val postNotificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        PaymentMonitorForegroundService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QrViewPlazaMayorTheme {
                MonitorRoute(
                    viewModel = viewModel,
                    onRefreshPermissions = ::refreshPermissionFlags,
                    onOpenNotificationSettings = {
                        startActivity(NotificationPermissionHelper.createNotificationListenerSettingsIntent())
                    },
                    onRequestBatteryExemption = {
                        runCatching {
                            startActivity(NotificationPermissionHelper.createBatteryOptimizationSettingsIntent(this))
                        }.onFailure {
                            startActivity(NotificationPermissionHelper.createAppDetailsSettingsIntent(this))
                        }
                    },
                    onToggleForegroundService = { shouldStart ->
                        if (shouldStart) {
                            startForegroundMonitorWithPermissionCheck()
                        } else {
                            PaymentMonitorForegroundService.stop(this)
                        }
                    }
                )
            }
        }
    }

    private fun refreshPermissionFlags() {
        viewModel.onPermissionStatusRefreshed(
            notificationPermissionGranted = NotificationPermissionHelper.isNotificationAccessGranted(this),
            ignoringBatteryOptimizations = NotificationPermissionHelper.isIgnoringBatteryOptimizations(this)
        )
    }

    private fun startForegroundMonitorWithPermissionCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        PaymentMonitorForegroundService.start(this)
    }
}

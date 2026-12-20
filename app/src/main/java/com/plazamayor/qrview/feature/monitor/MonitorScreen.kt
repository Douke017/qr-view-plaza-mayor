package com.plazamayor.qrview.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plazamayor.qrview.core.designsystem.theme.QrViewPlazaMayorTheme
import com.plazamayor.qrview.core.domain.model.ParseStatus
import com.plazamayor.qrview.core.domain.model.PaymentCapture
import com.plazamayor.qrview.core.domain.model.PaymentChannel
import com.plazamayor.qrview.core.domain.model.StoreConfig
import com.plazamayor.qrview.core.domain.model.SyncStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MonitorRoute(
    viewModel: MonitorViewModel,
    onRefreshPermissions: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onToggleForegroundService: (shouldStart: Boolean) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        onRefreshPermissions()
        onPauseOrDispose { }
    }

    MonitorScreen(
        uiState = uiState,
        onOpenNotificationSettings = onOpenNotificationSettings,
        onRequestBatteryExemption = onRequestBatteryExemption,
        onToggleForegroundService = onToggleForegroundService,
        onToggleBellSound = viewModel::onToggleBellSound,
        onToggleSyncEnabled = viewModel::onToggleSyncEnabled,
        onAllowPackage = viewModel::onAllowPackage,
        onRemovePackage = viewModel::onRemovePackage,
        onSaveBackendSettings = viewModel::onSaveBackendSettings,
        onRetryOutboxSync = viewModel::onRetryOutboxSync,
        onClearCaptures = viewModel::onClearCaptures,
        onOpenSettings = viewModel::onOpenSettings,
        onDismissSettings = viewModel::onDismissSettings,
        onMessageShown = viewModel::onMessageShown
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    uiState: MonitorUiState,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onToggleForegroundService: (shouldStart: Boolean) -> Unit,
    onToggleBellSound: (Boolean) -> Unit,
    onToggleSyncEnabled: (Boolean) -> Unit,
    onAllowPackage: (String) -> Unit,
    onRemovePackage: (String) -> Unit,
    onSaveBackendSettings: (String, String, String) -> Unit,
    onRetryOutboxSync: () -> Unit,
    onClearCaptures: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissSettings: () -> Unit,
    onMessageShown: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "QR View Plaza Mayor",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Sucursal: ${uiState.config.branchId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onToggleBellSound(!uiState.config.bellSoundEnabled) }) {
                        Icon(
                            imageVector = if (uiState.config.bellSoundEnabled) {
                                Icons.AutoMirrored.Filled.VolumeUp
                            } else {
                                Icons.AutoMirrored.Filled.VolumeOff
                            },
                            contentDescription = if (uiState.config.bellSoundEnabled) {
                                "Silenciar campana"
                            } else {
                                "Activar campana"
                            }
                        )
                    }
                    IconButton(onClick = onRetryOutboxSync) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Sincronizar cola pendiente"
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Configuración"
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "status_card") {
                TerminalHealthCard(
                    uiState = uiState,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onRequestBatteryExemption = onRequestBatteryExemption,
                    onToggleForegroundService = onToggleForegroundService
                )
            }

            item(key = "today_summary_card") {
                TodaySummaryCard(
                    todayCount = uiState.todayCount,
                    todayTotalBob = uiState.todayTotalBob,
                    totalCount = uiState.captures.size
                )
            }

            item(key = "captures_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Pagos QR Yape (${uiState.captures.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (uiState.captures.isNotEmpty()) {
                        TextButton(onClick = onClearCaptures) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                            Text("Limpiar")
                        }
                    }
                }
            }

            if (uiState.captures.isEmpty()) {
                item(key = "empty_state") {
                    EmptyCapturesCard()
                }
            } else {
                items(
                    items = uiState.captures,
                    key = { it.idempotencyKey }
                ) { capture ->
                    PaymentCaptureCard(capture = capture)
                }
            }
        }
    }

    if (uiState.isSettingsSheetOpen) {
        SettingsSheet(
            config = uiState.config,
            onDismiss = onDismissSettings,
            onToggleBellSound = onToggleBellSound,
            onToggleSyncEnabled = onToggleSyncEnabled,
            onSaveBackendSettings = onSaveBackendSettings,
            onAddPackage = onAllowPackage,
            onRemovePackage = onRemovePackage
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TerminalHealthCard(
    uiState: MonitorUiState,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onToggleForegroundService: (Boolean) -> Unit
) {
    val isReady = uiState.isNotificationPermissionGranted && uiState.isListenerConnected
    val containerColor = if (isReady) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isReady) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                    contentDescription = null
                )
                Text(
                    text = if (isReady) "Escucha Yape activa" else "Permiso de notificaciones pendiente",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            val syncSummary = when {
                !uiState.config.isBackendConfigured -> "Solo registro local (servidor Heroku pendiente de configurar)."
                !uiState.config.syncEnabled -> "Servidor configurado pero envío automático desactivado."
                uiState.pendingOutboxCount > 0 -> "Cola Outbox: ${uiState.pendingOutboxCount} pago(s) pendiente(s) de envío."
                else -> "Sincronización activa con ${uiState.config.backendBaseUrl}"
            }
            Text(
                text = syncSummary,
                style = MaterialTheme.typography.bodySmall
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AssistChip(
                    onClick = onOpenNotificationSettings,
                    label = {
                        Text(
                            if (uiState.isNotificationPermissionGranted) "Acceso notificaciones: OK"
                            else "Activar acceso a notificaciones"
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (uiState.isNotificationPermissionGranted) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.ErrorOutline
                            },
                            contentDescription = null
                        )
                    }
                )

                AssistChip(
                    onClick = { onToggleForegroundService(!uiState.isForegroundServiceRunning) },
                    label = {
                        Text(
                            if (uiState.isForegroundServiceRunning) "Detener servicio 24/7"
                            else "Iniciar servicio 24/7"
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (uiState.isForegroundServiceRunning) {
                                Icons.Default.Stop
                            } else {
                                Icons.Default.PlayArrow
                            },
                            contentDescription = null
                        )
                    }
                )

                if (!uiState.isIgnoringBatteryOptimizations) {
                    AssistChip(
                        onClick = onRequestBatteryExemption,
                        label = { Text("Sin restricción de batería") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = null
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TodaySummaryCard(
    todayCount: Int,
    todayTotalBob: Double,
    totalCount: Int
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Recaudado hoy (Yape)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Bs ${String.format(Locale.US, "%.2f", todayTotalBob)}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$todayCount hoy",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$totalCount acumulados",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyCapturesCard() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Esperando pagos QR de Yape",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Solo se registran cobros válidos recibidos desde Yape Bolivia. Las demás notificaciones del teléfono se ignoran automáticamente.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PaymentCaptureCard(
    capture: PaymentCapture
) {
    val timeFormatter = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }
    val formattedTime = remember(capture.capturedAtMillis) {
        timeFormatter.format(Date(capture.capturedAtMillis))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val symbol = if (capture.currency == "USD") "US$" else "Bs"
                val amountLabel = capture.amount?.let {
                    "$symbol ${String.format(Locale.US, "%.2f", it)}"
                } ?: "Monto no disponible"

                Text(
                    text = amountLabel,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!capture.senderName.isNullOrBlank() || !capture.referenceCode.isNullOrBlank()) {
                val meta = buildString {
                    capture.senderName?.let { append("De: $it") }
                    capture.referenceCode?.let {
                        if (isNotEmpty()) append(" · ")
                        append("Op: $it")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }

            Text(
                text = "${capture.rawTitle}: ${capture.rawText}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SuggestionChip(
                    onClick = {},
                    label = { Text("Yape Bolivia") }
                )

                SuggestionChip(
                    onClick = {},
                    label = {
                        Text(
                            when (capture.syncStatus) {
                                SyncStatus.SYNCED -> "Enviado"
                                SyncStatus.PENDING -> "En cola"
                                SyncStatus.FAILED -> "Error (${capture.syncAttempts})"
                            }
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = when (capture.syncStatus) {
                                SyncStatus.SYNCED -> Icons.Default.CloudDone
                                SyncStatus.PENDING -> Icons.Default.CloudQueue
                                SyncStatus.FAILED -> Icons.Default.ErrorOutline
                            },
                            contentDescription = null
                        )
                    }
                )
            }

            if (!capture.lastSyncError.isNullOrBlank()) {
                Text(
                    text = "Último error: ${capture.lastSyncError}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MonitorScreenPreview() {
    QrViewPlazaMayorTheme {
        MonitorScreen(
            uiState = MonitorUiState(
                isNotificationPermissionGranted = true,
                isListenerConnected = true,
                isForegroundServiceRunning = true,
                isIgnoringBatteryOptimizations = true,
                todayCount = 1,
                todayTotalBob = 35.50,
                config = StoreConfig(
                    backendBaseUrl = "https://plaza-mayor-qr.herokuapp.com",
                    branchId = "plaza-mayor-central",
                    syncEnabled = true
                ),
                captures = listOf(
                    PaymentCapture(
                        id = 1L,
                        idempotencyKey = "yape-1",
                        sourcePackage = StoreConfig.YAPE_BOLIVIA_PACKAGE,
                        channel = PaymentChannel.YAPE_BOLIVIA,
                        rawTitle = "Yape",
                        rawText = "Carlos Mamani te yapeó Bs 35.50",
                        amount = 35.50,
                        currency = "BOB",
                        senderName = "Carlos Mamani",
                        referenceCode = null,
                        parseStatus = ParseStatus.PARSED,
                        syncStatus = SyncStatus.SYNCED,
                        capturedAtMillis = 1_765_000_000_000L
                    )
                )
            ),
            onOpenNotificationSettings = {},
            onRequestBatteryExemption = {},
            onToggleForegroundService = {},
            onToggleBellSound = {},
            onToggleSyncEnabled = {},
            onAllowPackage = {},
            onRemovePackage = {},
            onSaveBackendSettings = { _, _, _ -> },
            onRetryOutboxSync = {},
            onClearCaptures = {},
            onOpenSettings = {},
            onDismissSettings = {},
            onMessageShown = {}
        )
    }
}

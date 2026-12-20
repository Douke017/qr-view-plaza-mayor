package com.plazamayor.qrview.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plazamayor.qrview.core.domain.model.StoreConfig

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    config: StoreConfig,
    onDismiss: () -> Unit,
    onToggleBellSound: (Boolean) -> Unit,
    onToggleSyncEnabled: (Boolean) -> Unit,
    onSaveBackendSettings: (url: String, branchId: String, apiKey: String) -> Unit,
    onAddPackage: (String) -> Unit,
    onRemovePackage: (String) -> Unit
) {
    var backendUrl by remember(config.backendBaseUrl) { mutableStateOf(config.backendBaseUrl) }
    var branchId by remember(config.branchId) { mutableStateOf(config.branchId) }
    var apiKey by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var newPackageName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Configuración del Terminal",
                style = MaterialTheme.typography.titleLarge
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sonido de campana al recibir QR",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = "Suena automáticamente con cada pago válido de Yape",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.bellSoundEnabled,
                    onCheckedChange = onToggleBellSound
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            OutlinedTextField(
                value = backendUrl,
                onValueChange = { backendUrl = it },
                label = { Text("URL del Backend (Heroku)") },
                placeholder = { Text("https://tu-app.herokuapp.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = branchId,
                onValueChange = { branchId = it },
                label = { Text("ID de Sucursal (branchId)") },
                placeholder = { Text("sucursal-principal") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key (Header X-API-Key)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Envío automático al servidor",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = "Guarda al instante; reintenta en segundo plano si falla el Wi-Fi",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.syncEnabled,
                    onCheckedChange = onToggleSyncEnabled
                )
            }

            Button(
                onClick = { onSaveBackendSettings(backendUrl, branchId, apiKey) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Guardar y conectar al servidor")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = "App permitida (solo Yape Bolivia)",
                style = MaterialTheme.typography.titleMedium
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newPackageName,
                    onValueChange = { newPackageName = it },
                    label = { Text("Package name") },
                    placeholder = { Text(StoreConfig.YAPE_BOLIVIA_PACKAGE) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (newPackageName.isNotBlank()) {
                            onAddPackage(newPackageName)
                            newPackageName = ""
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Agregar paquete"
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                config.allowedPackages.sorted().forEach { pkg ->
                    InputChip(
                        selected = true,
                        onClick = { onRemovePackage(pkg) },
                        label = { Text(pkg) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Quitar $pkg"
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

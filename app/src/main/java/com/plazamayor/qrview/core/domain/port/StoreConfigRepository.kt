package com.plazamayor.qrview.core.domain.port

import com.plazamayor.qrview.core.domain.model.StoreConfig
import kotlinx.coroutines.flow.Flow

interface StoreConfigRepository {
    fun observeConfig(): Flow<StoreConfig>
    suspend fun getCurrentConfig(): StoreConfig
    suspend fun updateBackendSettings(
        backendBaseUrl: String,
        branchId: String,
        apiKey: String,
        syncEnabled: Boolean
    )
    suspend fun setBellSoundEnabled(enabled: Boolean)
    suspend fun setSyncEnabled(enabled: Boolean)
    suspend fun addAllowedPackage(packageName: String)
    suspend fun removeAllowedPackage(packageName: String)
}

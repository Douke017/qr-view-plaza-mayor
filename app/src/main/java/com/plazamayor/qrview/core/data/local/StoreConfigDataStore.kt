package com.plazamayor.qrview.core.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.plazamayor.qrview.core.domain.model.StoreConfig
import com.plazamayor.qrview.core.domain.port.StoreConfigRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.storeConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qr_view_store_config"
)

class StoreConfigDataStore(
    private val context: Context
) : StoreConfigRepository {

    override fun observeConfig(): Flow<StoreConfig> =
        context.storeConfigDataStore.data.map { prefs -> prefs.toStoreConfig() }

    override suspend fun getCurrentConfig(): StoreConfig =
        observeConfig().first()

    override suspend fun updateBackendSettings(
        backendBaseUrl: String,
        branchId: String,
        apiKey: String,
        syncEnabled: Boolean
    ) {
        context.storeConfigDataStore.edit { prefs ->
            prefs[KEY_BACKEND_URL] = backendBaseUrl.trim().trimEnd('/')
            prefs[KEY_BRANCH_ID] = branchId.trim()
            prefs[KEY_API_KEY] = apiKey.trim()
            prefs[KEY_SYNC_ENABLED] = syncEnabled
        }
    }

    override suspend fun setBellSoundEnabled(enabled: Boolean) {
        context.storeConfigDataStore.edit { prefs ->
            prefs[KEY_BELL_SOUND_ENABLED] = enabled
        }
    }

    override suspend fun setSyncEnabled(enabled: Boolean) {
        context.storeConfigDataStore.edit { prefs ->
            prefs[KEY_SYNC_ENABLED] = enabled
        }
    }

    override suspend fun addAllowedPackage(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        context.storeConfigDataStore.edit { prefs ->
            val current = prefs[KEY_ALLOWED_PACKAGES] ?: StoreConfig.DEFAULT_ALLOWED_PACKAGES
            prefs[KEY_ALLOWED_PACKAGES] = current + cleaned
        }
    }

    override suspend fun removeAllowedPackage(packageName: String) {
        context.storeConfigDataStore.edit { prefs ->
            val current = prefs[KEY_ALLOWED_PACKAGES] ?: StoreConfig.DEFAULT_ALLOWED_PACKAGES
            prefs[KEY_ALLOWED_PACKAGES] = current - packageName
        }
    }

    private fun Preferences.toStoreConfig(): StoreConfig = StoreConfig(
        backendBaseUrl = this[KEY_BACKEND_URL] ?: "",
        branchId = this[KEY_BRANCH_ID] ?: "sucursal-principal",
        apiKey = this[KEY_API_KEY] ?: "",
        allowedPackages = this[KEY_ALLOWED_PACKAGES] ?: StoreConfig.DEFAULT_ALLOWED_PACKAGES,
        bellSoundEnabled = this[KEY_BELL_SOUND_ENABLED] ?: true,
        syncEnabled = this[KEY_SYNC_ENABLED] ?: false
    )

    private companion object {
        val KEY_BACKEND_URL = stringPreferencesKey("backend_base_url")
        val KEY_BRANCH_ID = stringPreferencesKey("branch_id")
        val KEY_API_KEY = stringPreferencesKey("api_key")
        val KEY_ALLOWED_PACKAGES = stringSetPreferencesKey("allowed_packages_yape_v2")
        val KEY_BELL_SOUND_ENABLED = booleanPreferencesKey("bell_sound_enabled")
        val KEY_SYNC_ENABLED = booleanPreferencesKey("sync_enabled")
    }
}

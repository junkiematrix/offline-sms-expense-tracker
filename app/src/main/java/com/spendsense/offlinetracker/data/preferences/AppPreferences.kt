package com.spendsense.offlinetracker.data.preferences

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SettingsState(
    val cloudSyncEnabled: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val useGpuBackend: Boolean = false,
    val selectedModelId: String = "qwen3.5-0.8b-mixed48",
    val lastCloudSyncAt: Long? = null,
    val customModelUrl: String = ""
)

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("spendsense_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun load(): SettingsState = SettingsState(
        cloudSyncEnabled = prefs.getBoolean(KEY_CLOUD_SYNC, false),
        wifiOnlyDownload = prefs.getBoolean(KEY_WIFI_ONLY, true),
        useGpuBackend = prefs.getBoolean(KEY_USE_GPU, false),
        selectedModelId = prefs.getString(KEY_MODEL_ID, "qwen3.5-0.8b-mixed48") ?: "qwen3.5-0.8b-mixed48",
        lastCloudSyncAt = prefs.getLong(KEY_LAST_SYNC, 0L).takeIf { it > 0L },
        customModelUrl = prefs.getString(KEY_CUSTOM_URL, "") ?: ""
    )

    fun setCloudSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLOUD_SYNC, enabled).apply()
        _state.value = load()
    }

    fun setWifiOnlyDownload(wifiOnly: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
        _state.value = load()
    }

    fun setUseGpuBackend(useGpu: Boolean) {
        prefs.edit().putBoolean(KEY_USE_GPU, useGpu).apply()
        _state.value = load()
    }

    fun setSelectedModelId(modelId: String) {
        prefs.edit().putString(KEY_MODEL_ID, modelId).apply()
        _state.value = load()
    }

    fun setLastCloudSyncAt(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC, timestamp).apply()
        _state.value = load()
    }

    fun setCustomModelUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_URL, url).apply()
        _state.value = load()
    }

    fun getLastInboxSyncAt(): Long = prefs.getLong(KEY_LAST_INBOX_SYNC, 0L)

    fun setLastInboxSyncAt(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_INBOX_SYNC, timestamp).apply()
    }

    companion object {
        private const val KEY_CLOUD_SYNC = "cloud_sync_enabled"
        private const val KEY_WIFI_ONLY = "wifi_only_download"
        private const val KEY_USE_GPU = "use_gpu_backend"
        private const val KEY_MODEL_ID = "selected_model_id"
        private const val KEY_LAST_SYNC = "last_cloud_sync_at"
        private const val KEY_CUSTOM_URL = "custom_model_url"
        private const val KEY_LAST_INBOX_SYNC = "last_inbox_sync_at"
    }
}

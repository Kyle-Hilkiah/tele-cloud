package com.telesync.wifi.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "telesync_settings")

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class AppSettings(
    val apiId: Int = 0,
    val apiHash: String = "",
    val targetSsid: String = "",
    val trustedSsids: List<String> = emptyList(),
    val targetChannelId: Long = 0L,
    val targetChannelTitle: String = "",
    val autoSyncEnabled: Boolean = true,
    /** When true (Original default), always sends everything as raw InputMessageDocument with full quality & EXIF. When false (Smart), viewable photos & MP4 videos show inline previews while PDFs/RAW/large files send as files. */
    val sendAsOriginalDocument: Boolean = true,
    /** When true, only files modified on/after [backupSinceTimestamp] are automatically queued. */
    val onlyBackupNewFiles: Boolean = false,
    val backupSinceTimestamp: Long = 0L,
    val syncIntervalMinutes: Int = 15,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
) {
    val allTrustedSsids: List<String>
        get() = buildList {
            if (targetSsid.isNotBlank()) add(targetSsid.trim())
            trustedSsids.forEach { s ->
                val cleaned = s.trim()
                if (cleaned.isNotBlank() && none { it.equals(cleaned, ignoreCase = false) }) {
                    add(cleaned)
                }
            }
        }

    val primarySsidLabel: String
        get() {
            val list = allTrustedSsids
            return when {
                list.isEmpty() -> "Trusted Wi-Fi"
                list.size == 1 -> list.first()
                else -> "Trusted Wi-Fi (${list.size})"
            }
        }

    val hasTelegramApiCredentials: Boolean
        get() = apiId > 0 && apiHash.isNotBlank()

    val isFullyConfigured: Boolean
        get() = hasTelegramApiCredentials && allTrustedSsids.isNotEmpty() && targetChannelId != 0L
}

class AppSettingsRepository(private val context: Context) {

    private object Keys {
        val API_ID = intPreferencesKey("api_id")
        val API_HASH = stringPreferencesKey("api_hash")
        val TARGET_SSID = stringPreferencesKey("target_ssid")
        val TRUSTED_SSIDS = stringSetPreferencesKey("trusted_ssids")
        val TARGET_CHANNEL_ID = longPreferencesKey("target_channel_id")
        val TARGET_CHANNEL_TITLE = stringPreferencesKey("target_channel_title")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val SEND_AS_ORIGINAL_DOCUMENT = booleanPreferencesKey("send_as_original_document")
        val ONLY_BACKUP_NEW_FILES = booleanPreferencesKey("only_backup_new_files")
        val BACKUP_SINCE_TIMESTAMP = longPreferencesKey("backup_since_timestamp")
        val SYNC_INTERVAL_MINUTES = intPreferencesKey("sync_interval_minutes")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val legacySsid = prefs[Keys.TARGET_SSID]?.trim().orEmpty()
        val storedSet = prefs[Keys.TRUSTED_SSIDS].orEmpty().map { it.trim() }.filter { it.isNotBlank() }
        val merged = LinkedHashSet<String>().apply {
            if (legacySsid.isNotBlank()) add(legacySsid)
            addAll(storedSet)
        }.toList()
        AppSettings(
            apiId = prefs[Keys.API_ID] ?: 0,
            apiHash = prefs[Keys.API_HASH] ?: "",
            targetSsid = merged.firstOrNull().orEmpty(),
            trustedSsids = merged,
            targetChannelId = prefs[Keys.TARGET_CHANNEL_ID] ?: 0L,
            targetChannelTitle = prefs[Keys.TARGET_CHANNEL_TITLE] ?: "",
            autoSyncEnabled = prefs[Keys.AUTO_SYNC_ENABLED] ?: true,
            sendAsOriginalDocument = prefs[Keys.SEND_AS_ORIGINAL_DOCUMENT] ?: true,
            onlyBackupNewFiles = prefs[Keys.ONLY_BACKUP_NEW_FILES] ?: false,
            backupSinceTimestamp = prefs[Keys.BACKUP_SINCE_TIMESTAMP] ?: 0L,
            syncIntervalMinutes = prefs[Keys.SYNC_INTERVAL_MINUTES] ?: 15,
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.SYSTEM.name)
            }.getOrDefault(AppThemeMode.SYSTEM)
        )
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun saveTelegramCredentials(apiId: Int, apiHash: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.API_ID] = apiId
            prefs[Keys.API_HASH] = apiHash.trim()
        }
    }

    suspend fun saveTargetSsid(ssid: String) {
        addTrustedSsid(ssid)
    }

    suspend fun addTrustedSsid(ssid: String) {
        val cleaned = ssid.trim().removeSurrounding("\"")
        if (cleaned.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = LinkedHashSet<String>().apply {
                val legacy = prefs[Keys.TARGET_SSID]?.trim().orEmpty()
                if (legacy.isNotBlank()) add(legacy)
                prefs[Keys.TRUSTED_SSIDS]?.forEach { s -> if (s.isNotBlank()) add(s.trim()) }
                add(cleaned)
            }
            prefs[Keys.TRUSTED_SSIDS] = current
            prefs[Keys.TARGET_SSID] = current.firstOrNull().orEmpty()
        }
    }

    suspend fun removeTrustedSsid(ssid: String) {
        val cleaned = ssid.trim().removeSurrounding("\"")
        context.dataStore.edit { prefs ->
            val current = LinkedHashSet<String>().apply {
                val legacy = prefs[Keys.TARGET_SSID]?.trim().orEmpty()
                if (legacy.isNotBlank()) add(legacy)
                prefs[Keys.TRUSTED_SSIDS]?.forEach { s -> if (s.isNotBlank()) add(s.trim()) }
                remove(cleaned)
            }
            prefs[Keys.TRUSTED_SSIDS] = current
            prefs[Keys.TARGET_SSID] = current.firstOrNull().orEmpty()
        }
    }

    suspend fun saveTargetChannel(channelId: Long, channelTitle: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TARGET_CHANNEL_ID] = channelId
            prefs[Keys.TARGET_CHANNEL_TITLE] = channelTitle
        }
    }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_SYNC_ENABLED] = enabled
        }
    }

    suspend fun setSendAsOriginalDocument(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SEND_AS_ORIGINAL_DOCUMENT] = enabled
        }
    }

    suspend fun setOnlyBackupNewFiles(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ONLY_BACKUP_NEW_FILES] = enabled
            if (enabled) {
                prefs[Keys.BACKUP_SINCE_TIMESTAMP] = System.currentTimeMillis()
            }
        }
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYNC_INTERVAL_MINUTES] = minutes.coerceAtLeast(15)
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }
}

package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "osama_settings")

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    ARABIC("ar")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val wifiOnly: Boolean = false,
    val autoOrganizeByType: Boolean = true,
    val maxConcurrentDownloads: Int = 3,
    val connectionsPerDownload: Int = 4,
    val notificationsEnabled: Boolean = true,
    val customTreeUri: String? = null,
    val customLocationLabel: String? = null
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val AUTO_ORGANIZE = booleanPreferencesKey("auto_organize")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val CONNECTIONS_PER_FILE = intPreferencesKey("connections_per_file")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val CUSTOM_TREE_URI = stringPreferencesKey("custom_tree_uri")
        val CUSTOM_LOCATION_LABEL = stringPreferencesKey("custom_location_label")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { ThemeMode.valueOf(it) }.getOrNull()
            } ?: ThemeMode.DARK,
            language = prefs[Keys.LANGUAGE]?.let {
                runCatching { AppLanguage.valueOf(it) }.getOrNull()
            } ?: AppLanguage.SYSTEM,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            autoOrganizeByType = prefs[Keys.AUTO_ORGANIZE] ?: true,
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 3).coerceIn(1, 5),
            connectionsPerDownload = (prefs[Keys.CONNECTIONS_PER_FILE] ?: 4).coerceIn(1, 8),
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            customTreeUri = prefs[Keys.CUSTOM_TREE_URI],
            customLocationLabel = prefs[Keys.CUSTOM_LOCATION_LABEL]
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setAutoOrganize(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_ORGANIZE] = enabled }
    }

    suspend fun setMaxConcurrentDownloads(count: Int) {
        context.settingsDataStore.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 5) }
    }

    suspend fun setConnectionsPerDownload(count: Int) {
        context.settingsDataStore.edit { it[Keys.CONNECTIONS_PER_FILE] = count.coerceIn(1, 8) }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setCustomLocation(treeUri: String?, label: String?) {
        context.settingsDataStore.edit { prefs ->
            if (treeUri != null) {
                prefs[Keys.CUSTOM_TREE_URI] = treeUri
                if (label != null) prefs[Keys.CUSTOM_LOCATION_LABEL] = label
            } else {
                prefs.remove(Keys.CUSTOM_TREE_URI)
                prefs.remove(Keys.CUSTOM_LOCATION_LABEL)
            }
        }
    }
}

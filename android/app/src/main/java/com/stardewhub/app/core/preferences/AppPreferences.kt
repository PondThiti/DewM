package com.stardewhub.app.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stardewhub.app.core.common.AppConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class AppThemeMode { SYSTEM, LIGHT, DARK }

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    THAI("th")
}

enum class ModStorageMode {
    DIRECT_SHARED,
    CUSTOM_SAF
}

data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val modStorageMode: ModStorageMode = ModStorageMode.DIRECT_SHARED,
    val directModsRelativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH,
    val modsTreeUri: String? = null,
    val savesTreeUri: String? = null,
    val smapiRepoUrl: String = AppConstants.DEFAULT_SMAPI_GITHUB_REPO,
    val nexusApiKey: String = "",
    val nexusUsername: String? = null,
    val nexusIsPremium: Boolean = false,
    val useShizukuFallback: Boolean = false,
    val customGameSourceUri: String? = null,
    val customGameSourcePath: String? = null,
    val preferredGameSourceId: String? = null
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "dewm_settings")

@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val MOD_STORAGE_MODE = stringPreferencesKey("mod_storage_mode")
        val DIRECT_MODS_RELATIVE_PATH = stringPreferencesKey("direct_mods_relative_path")
        val MODS_TREE_URI = stringPreferencesKey("mods_tree_uri")
        val SAVES_TREE_URI = stringPreferencesKey("saves_tree_uri")
        val SMAPI_REPO_URL = stringPreferencesKey("smapi_repo_url")
        val NEXUS_API_KEY = stringPreferencesKey("nexus_api_key")
        val NEXUS_USERNAME = stringPreferencesKey("nexus_username")
        val NEXUS_IS_PREMIUM = booleanPreferencesKey("nexus_is_premium")
        val USE_SHIZUKU_FALLBACK = booleanPreferencesKey("use_shizuku_fallback")
        val CUSTOM_GAME_SOURCE_URI = stringPreferencesKey("custom_game_source_uri")
        val CUSTOM_GAME_SOURCE_PATH = stringPreferencesKey("custom_game_source_path")
        val PREFERRED_GAME_SOURCE_ID = stringPreferencesKey("preferred_game_source_id")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.SYSTEM.name)
            }.getOrDefault(AppThemeMode.SYSTEM),
            language = runCatching {
                AppLanguage.valueOf(prefs[Keys.LANGUAGE] ?: AppLanguage.SYSTEM.name)
            }.getOrDefault(AppLanguage.SYSTEM),
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            modStorageMode = runCatching {
                ModStorageMode.valueOf(prefs[Keys.MOD_STORAGE_MODE] ?: ModStorageMode.DIRECT_SHARED.name)
            }.getOrDefault(ModStorageMode.DIRECT_SHARED),
            directModsRelativePath = prefs[Keys.DIRECT_MODS_RELATIVE_PATH]
                ?.takeIf { it.isNotBlank() }
                ?: AppConstants.DEFAULT_MODS_RELATIVE_PATH,
            modsTreeUri = prefs[Keys.MODS_TREE_URI],
            savesTreeUri = prefs[Keys.SAVES_TREE_URI],
            smapiRepoUrl = prefs[Keys.SMAPI_REPO_URL]?.takeIf { it.isNotBlank() }
                ?: AppConstants.DEFAULT_SMAPI_GITHUB_REPO,
            nexusApiKey = prefs[Keys.NEXUS_API_KEY] ?: "",
            nexusUsername = prefs[Keys.NEXUS_USERNAME],
            nexusIsPremium = prefs[Keys.NEXUS_IS_PREMIUM] ?: false,
            useShizukuFallback = prefs[Keys.USE_SHIZUKU_FALLBACK] ?: false,
            customGameSourceUri = prefs[Keys.CUSTOM_GAME_SOURCE_URI],
            customGameSourcePath = prefs[Keys.CUSTOM_GAME_SOURCE_PATH],
            preferredGameSourceId = prefs[Keys.PREFERRED_GAME_SOURCE_ID]
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setModStorageMode(mode: ModStorageMode) {
        context.settingsDataStore.edit { it[Keys.MOD_STORAGE_MODE] = mode.name }
    }

    suspend fun setDirectModsRelativePath(relativePath: String) {
        val clean = relativePath.trim().trim('/').ifBlank { AppConstants.DEFAULT_MODS_RELATIVE_PATH }
        context.settingsDataStore.edit { it[Keys.DIRECT_MODS_RELATIVE_PATH] = clean }
    }

    suspend fun setModsTreeUri(uri: String?) {
        context.settingsDataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.MODS_TREE_URI) else prefs[Keys.MODS_TREE_URI] = uri
        }
    }

    suspend fun setSavesTreeUri(uri: String?) {
        context.settingsDataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.SAVES_TREE_URI) else prefs[Keys.SAVES_TREE_URI] = uri
        }
    }

    suspend fun setSmapiRepoUrl(url: String) {
        context.settingsDataStore.edit {
            it[Keys.SMAPI_REPO_URL] = url.trim().ifBlank { AppConstants.DEFAULT_SMAPI_GITHUB_REPO }
        }
    }

    suspend fun setNexusCredentials(apiKey: String, username: String?, isPremium: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.NEXUS_API_KEY] = apiKey.trim()
            if (username.isNullOrBlank()) prefs.remove(Keys.NEXUS_USERNAME) else prefs[Keys.NEXUS_USERNAME] = username
            prefs[Keys.NEXUS_IS_PREMIUM] = isPremium
        }
    }

    suspend fun setUseShizukuFallback(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_SHIZUKU_FALLBACK] = enabled }
    }

    suspend fun setCustomGameSourceUri(uri: String?) {
        context.settingsDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(Keys.CUSTOM_GAME_SOURCE_URI)
            else prefs[Keys.CUSTOM_GAME_SOURCE_URI] = uri
        }
    }

    suspend fun setCustomGameSourcePath(path: String?) {
        context.settingsDataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(Keys.CUSTOM_GAME_SOURCE_PATH)
            else prefs[Keys.CUSTOM_GAME_SOURCE_PATH] = path
        }
    }

    suspend fun setPreferredGameSourceId(id: String?) {
        context.settingsDataStore.edit { prefs ->
            if (id.isNullOrBlank()) prefs.remove(Keys.PREFERRED_GAME_SOURCE_ID)
            else prefs[Keys.PREFERRED_GAME_SOURCE_ID] = id
        }
    }

    suspend fun clearCustomGameSource() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_GAME_SOURCE_URI)
            prefs.remove(Keys.CUSTOM_GAME_SOURCE_PATH)
            prefs.remove(Keys.PREFERRED_GAME_SOURCE_ID)
        }
    }
}

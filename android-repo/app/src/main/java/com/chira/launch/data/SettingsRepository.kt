package com.chira.launch.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chira.launch.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.chiraSettingsDataStore by preferencesDataStore(name = "chira_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val DEFAULT_RAM_MB = intPreferencesKey("default_ram_mb")
        val DOWNLOAD_THREADS = intPreferencesKey("download_threads")
        val RENDERER = stringPreferencesKey("renderer")
        val AZURE_CLIENT_ID_OVERRIDE = stringPreferencesKey("azure_client_id_override")
        val CURSEFORGE_API_KEY_OVERRIDE = stringPreferencesKey("curseforge_api_key_override")
        val AUTO_HIDE_CONTROLS = booleanPreferencesKey("auto_hide_controls")
        val SELECTED_INSTANCE_ID = stringPreferencesKey("selected_instance_id")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val GITHUB_BRANCH = stringPreferencesKey("github_branch")
    }

    val settingsFlow: Flow<LauncherSettings> = context.chiraSettingsDataStore.data.map { prefs ->
        LauncherSettings(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            defaultRamMb = (prefs[Keys.DEFAULT_RAM_MB] ?: 2048).coerceIn(512, 8192),
            downloadThreads = (prefs[Keys.DOWNLOAD_THREADS] ?: 12).coerceIn(4, 16),
            renderer = prefs[Keys.RENDERER] ?: "mobileglues",
            azureClientIdOverride = prefs[Keys.AZURE_CLIENT_ID_OVERRIDE] ?: "",
            curseForgeApiKeyOverride = prefs[Keys.CURSEFORGE_API_KEY_OVERRIDE] ?: "",
            autoHideControlsOnHardwareInput = prefs[Keys.AUTO_HIDE_CONTROLS] ?: true,
            selectedInstanceId = prefs[Keys.SELECTED_INSTANCE_ID] ?: "",
            githubRepo = prefs[Keys.GITHUB_REPO] ?: BuildConfig.GITHUB_REPO,
            githubBranch = prefs[Keys.GITHUB_BRANCH] ?: BuildConfig.GITHUB_BRANCH
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.chiraSettingsDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setDefaultRamMb(ramMb: Int) {
        context.chiraSettingsDataStore.edit { it[Keys.DEFAULT_RAM_MB] = ramMb.coerceIn(512, 8192) }
    }

    suspend fun setDownloadThreads(threads: Int) {
        context.chiraSettingsDataStore.edit { it[Keys.DOWNLOAD_THREADS] = threads.coerceIn(4, 16) }
    }

    suspend fun setRenderer(renderer: String) {
        context.chiraSettingsDataStore.edit { it[Keys.RENDERER] = renderer }
    }

    suspend fun setSelectedInstanceId(id: String) {
        context.chiraSettingsDataStore.edit { it[Keys.SELECTED_INSTANCE_ID] = id }
    }

    suspend fun setAzureClientIdOverride(clientId: String) {
        context.chiraSettingsDataStore.edit { it[Keys.AZURE_CLIENT_ID_OVERRIDE] = clientId.trim() }
    }

    suspend fun setGitHubRepo(repo: String) {
        context.chiraSettingsDataStore.edit { it[Keys.GITHUB_REPO] = repo.trim() }
    }

    suspend fun setGitHubBranch(branch: String) {
        context.chiraSettingsDataStore.edit { it[Keys.GITHUB_BRANCH] = branch.trim() }
    }
}

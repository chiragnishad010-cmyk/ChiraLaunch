package com.chira.launch

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.room.Room
import com.chira.launch.auth.MicrosoftAuthClient
import com.chira.launch.auth.SecureTokenStore
import com.chira.launch.auth.TokenRedactor
import com.chira.launch.data.ChiraDatabase
import com.chira.launch.data.SettingsRepository
import com.chira.launch.install.VersionInstaller
import com.chira.launch.mods.ModrinthClient
import com.chira.launch.runtime.RuntimeManager
import com.chira.launch.update.GitHubUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class ChiraApplication : Application() {

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "chira_downloads"
        private const val MAX_LOG_LINES = 500
    }

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var chiraRootDir: File
        private set
    lateinit var httpClient: OkHttpClient
        private set
    lateinit var database: ChiraDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var tokenStore: SecureTokenStore
        private set
    lateinit var microsoftAuth: MicrosoftAuthClient
        private set
    lateinit var modrinthClient: ModrinthClient
        private set
    lateinit var runtimeManager: RuntimeManager
        private set
    lateinit var gitHubUpdater: GitHubUpdater
        private set
    lateinit var versionInstaller: VersionInstaller
        private set

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    override fun onCreate() {
        super.onCreate()

        // Scoped storage directory: no MANAGE_EXTERNAL_STORAGE required.
        val base = getExternalFilesDir(null) ?: filesDir
        chiraRootDir = File(base, "ChiraLaunch").apply {
            mkdirs()
            File(this, "instances").mkdirs()
            File(this, "versions").mkdirs()
            File(this, "libraries").mkdirs()
            File(this, "assets").mkdirs()
            File(this, "controls").mkdirs()
        }

        val okDispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }

        httpClient = OkHttpClient.Builder()
            .dispatcher(okDispatcher)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        val runtimeDir = File(filesDir, "runtimes").apply { mkdirs() }
        runtimeManager = RuntimeManager(runtimeDir, httpClient)

        database = Room.databaseBuilder(
            applicationContext,
            ChiraDatabase::class.java,
            "chira_launch.db"
        ).fallbackToDestructiveMigration().build()

        settingsRepository = SettingsRepository(applicationContext)
        tokenStore = SecureTokenStore(applicationContext)
        microsoftAuth = MicrosoftAuthClient(httpClient)
        modrinthClient = ModrinthClient(httpClient)
        gitHubUpdater = GitHubUpdater(httpClient)
        versionInstaller = VersionInstaller(httpClient, applicationContext)

        log("[INFO] ChiraLaunch initialized at ${chiraRootDir.absolutePath}")
        log("[INFO] Runtime strategy (b): external bionic OpenJDK + GL translator verified by SHA-256.")

        createNotificationChannels()
    }

    fun log(line: String) {
        val masked = TokenRedactor.mask(line)
        _logs.update { current ->
            if (current.size >= MAX_LOG_LINES) {
                current.drop(current.size - MAX_LOG_LINES + 1) + masked
            } else {
                current + masked
            }
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.download_channel_desc)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }
}

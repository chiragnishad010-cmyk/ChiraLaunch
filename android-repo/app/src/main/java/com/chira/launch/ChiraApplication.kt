package com.chira.launch

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.room.Room
import com.chira.launch.auth.MicrosoftAuthClient
import com.chira.launch.auth.SecureTokenStore
import com.chira.launch.data.ChiraDatabase
import com.chira.launch.install.VersionInstaller
import com.chira.launch.mods.ModrinthClient
import com.chira.launch.runtime.RuntimeManager
import com.chira.launch.update.GitHubUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class ChiraApplication : Application() {

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "chira_downloads"
    }

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var chiraRootDir: File
        private set
    lateinit var httpClient: OkHttpClient
        private set
    lateinit var database: ChiraDatabase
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

        val runtimeDir = File(filesDir, "runtimes").apply { mkdirs() }
        runtimeManager = RuntimeManager(runtimeDir)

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

        database = Room.databaseBuilder(
            applicationContext,
            ChiraDatabase::class.java,
            "chira_launch.db"
        ).fallbackToDestructiveMigration().build()

        tokenStore = SecureTokenStore(applicationContext)
        microsoftAuth = MicrosoftAuthClient(httpClient)
        modrinthClient = ModrinthClient(httpClient)
        gitHubUpdater = GitHubUpdater(httpClient)
        versionInstaller = VersionInstaller(httpClient)

        createNotificationChannels()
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

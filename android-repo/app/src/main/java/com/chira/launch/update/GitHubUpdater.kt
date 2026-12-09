package com.chira.launch.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.chira.launch.install.HashVerifier
import com.chira.launch.net.ChiraJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

@Serializable
data class UpdateManifest(
    val repo: String = "",
    val branch: String = "main",
    val commitSha: String = "",
    val shortSha: String = "",
    val commitMessage: String = "",
    val versionName: String = "",
    val versionCode: Int = 1,
    val builtAt: String = "",
    val apkFileName: String = "ChiraLaunch.apk",
    val apkSha256: String = "",
    val changedFiles: List<String> = emptyList()
)

@Serializable
private data class GitHubCommitResponse(
    val sha: String,
    val commit: GitHubCommitMeta,
    val files: List<GitHubDiffFile> = emptyList()
)

@Serializable
private data class GitHubCommitMeta(
    val message: String = "",
    val author: GitHubAuthorMeta? = null
)

@Serializable
private data class GitHubAuthorMeta(
    val name: String = "",
    val date: String = ""
)

@Serializable
private data class GitHubCompareResponse(
    @SerialName("ahead_by") val aheadBy: Int = 0,
    val files: List<GitHubDiffFile> = emptyList()
)

@Serializable
private data class GitHubDiffFile(
    val filename: String,
    val status: String = "modified",
    val additions: Int = 0,
    val deletions: Int = 0,
    @SerialName("raw_url") val rawUrl: String? = null
)

@Serializable
private data class GitHubReleaseResponse(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val assets: List<GitHubReleaseAsset> = emptyList()
)

@Serializable
private data class GitHubReleaseAsset(
    val name: String,
    val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String
)

data class ChangedFileInfo(
    val filename: String,
    val status: String,
    val additions: Int,
    val deletions: Int,
    val syncedLocally: Boolean = false
)

data class RepoUpdateStatus(
    val repoSlug: String,
    val branch: String,
    val installedSha: String,
    val latestSha: String,
    val commitMessage: String,
    val commitAuthor: String,
    val commitDate: String,
    val commitsAhead: Int,
    val hasNewCommit: Boolean,
    val changedFiles: List<ChangedFileInfo>,
    val syncedAssetCount: Int,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val apkSha256: String?,
    val apkBuiltForLatestCommit: Boolean,
    val manifestBuiltAt: String?
)

sealed class ApkInstallOutcome {
    data object InstallerLaunched : ApkInstallOutcome()
    data object NeedsInstallPermission : ApkInstallOutcome()
    data class Failed(val reason: String) : ApkInstallOutcome()
}

data class GitHubUpdateUiState(
    val checking: Boolean = false,
    val downloadingApk: Boolean = false,
    val downloadProgress: Int = 0,
    val statusMessage: String? = null,
    val needsPermissionPrompt: Boolean = false,
    val updateResult: RepoUpdateStatus? = null
)

class GitHubUpdater(private val http: OkHttpClient) {

    private val _uiState = MutableStateFlow(GitHubUpdateUiState())
    val uiState: StateFlow<GitHubUpdateUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeTask: Job? = null

    fun startCheckForUpdates(
        appScope: CoroutineScope,
        repoSlug: String,
        branch: String,
        installedSha: String,
        controlsDir: File,
        onLog: (String) -> Unit
    ) {
        if (_uiState.value.checking || _uiState.value.downloadingApk) return
        activeTask = appScope.launch {
            _uiState.value = _uiState.value.copy(
                checking = true,
                needsPermissionPrompt = false,
                statusMessage = "Checking public commits & rolling release on GitHub..."
            )
            try {
                val result = checkForUpdates(repoSlug, branch, installedSha, controlsDir)
                val msg = when {
                    !result.hasNewCommit ->
                        "Already on newest commit (${result.latestSha.take(7)})."
                    result.apkBuiltForLatestCommit && result.apkUrl != null ->
                        "New commit ${result.latestSha.take(7)} (${result.changedFiles.size} changed files). ChiraLaunch.apk is ready to install!"
                    result.apkUrl != null ->
                        "New commit ${result.latestSha.take(7)} found (${result.changedFiles.size} changed files). Latest ChiraLaunch.apk is still building in Actions or available from the previous commit."
                    else ->
                        "New commit ${result.latestSha.take(7)} found (${result.changedFiles.size} changed files). Push once to main so GitHub Actions publishes ChiraLaunch.apk to the 'latest' release."
                }
                _uiState.value = _uiState.value.copy(
                    checking = false,
                    updateResult = result,
                    statusMessage = msg
                )
                onLog("[INFO] GitHub update check: latest=${result.latestSha.take(7)}, changed=${result.changedFiles.size}, syncedAssets=${result.syncedAssetCount}")
            } catch (ce: CancellationException) {
                _uiState.value = _uiState.value.copy(checking = false)
                throw ce
            } catch (ex: Exception) {
                _uiState.value = _uiState.value.copy(
                    checking = false,
                    statusMessage = "Update check failed: ${ex.message}"
                )
            }
        }
    }

    fun startApkDownload(
        appScope: CoroutineScope,
        context: Context,
        apkUrl: String,
        expectedSha256: String?,
        onLog: (String) -> Unit
    ) {
        if (_uiState.value.downloadingApk || _uiState.value.checking) return
        val appContext = context.applicationContext
        activeTask = appScope.launch {
            _uiState.value = _uiState.value.copy(
                downloadingApk = true,
                downloadProgress = 0,
                needsPermissionPrompt = false,
                statusMessage = "Downloading ChiraLaunch.apk..."
            )
            when (val outcome = downloadAndInstallApk(
                context = appContext,
                apkUrl = apkUrl,
                expectedSha256 = expectedSha256,
                onProgress = { pct ->
                    _uiState.value = _uiState.value.copy(downloadProgress = pct)
                }
            )) {
                ApkInstallOutcome.InstallerLaunched -> {
                    _uiState.value = _uiState.value.copy(
                        downloadingApk = false,
                        downloadProgress = 100,
                        statusMessage = "Installer opened for ChiraLaunch.apk. Tap Install to update without losing your instances."
                    )
                    onLog("[INFO] Launched Android package installer for ChiraLaunch.apk")
                }
                ApkInstallOutcome.NeedsInstallPermission -> {
                    _uiState.value = _uiState.value.copy(
                        downloadingApk = false,
                        needsPermissionPrompt = true,
                        statusMessage = "Allow 'Install unknown apps' for ChiraLaunch, then tap Install ChiraLaunch.apk again."
                    )
                }
                is ApkInstallOutcome.Failed -> {
                    _uiState.value = _uiState.value.copy(
                        downloadingApk = false,
                        statusMessage = outcome.reason
                    )
                }
            }
        }
    }

    companion object {
        private val REPO_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
        private val BRANCH_REGEX = Regex("^[A-Za-z0-9._/-]{1,64}$")
        private val SHA_REGEX = Regex("^[a-fA-F0-9]{7,40}$")

        fun isValidRepoSlug(repo: String): Boolean = REPO_REGEX.matches(repo.trim())
        fun isValidBranch(branch: String): Boolean = BRANCH_REGEX.matches(branch.trim())
        fun isValidSha(sha: String): Boolean = SHA_REGEX.matches(sha.trim())

        fun parseManifest(raw: String): UpdateManifest? = try {
            ChiraJson.instance.decodeFromString(UpdateManifest.serializer(), raw)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkForUpdates(
        repoSlug: String,
        branch: String,
        installedSha: String,
        controlsDir: File
    ): RepoUpdateStatus = withContext(Dispatchers.IO) {
        val cleanRepo = repoSlug.trim()
        val cleanBranch = branch.trim().ifBlank { "main" }
        require(isValidRepoSlug(cleanRepo)) { "Enter a valid public GitHub repo (owner/repo)." }
        require(isValidBranch(cleanBranch)) { "Enter a valid branch name (e.g. main)." }

        val commitJson = getText("https://api.github.com/repos/$cleanRepo/commits/$cleanBranch")
        val latestCommit = ChiraJson.instance.decodeFromString(GitHubCommitResponse.serializer(), commitJson)
        val latestSha = latestCommit.sha
        val cleanInstalled = installedSha.trim()
        val hasNewCommit = !isValidSha(cleanInstalled) || !latestSha.startsWith(cleanInstalled, ignoreCase = true)

        var commitsAhead = if (hasNewCommit) 1 else 0
        val diffFiles: List<GitHubDiffFile> = if (
            isValidSha(cleanInstalled) && !latestSha.startsWith(cleanInstalled, ignoreCase = true)
        ) {
            try {
                val cmpJson = getText("https://api.github.com/repos/$cleanRepo/compare/$cleanInstalled...$latestSha")
                val cmp = ChiraJson.instance.decodeFromString(GitHubCompareResponse.serializer(), cmpJson)
                commitsAhead = cmp.aheadBy.coerceAtLeast(1)
                if (cmp.files.isNotEmpty()) cmp.files else latestCommit.files
            } catch (_: Exception) {
                latestCommit.files
            }
        } else {
            latestCommit.files
        }

        // Hot-sync any changed JSON control profiles directly into scoped storage.
        var syncedAssets = 0
        val changedFileInfos = diffFiles.map { file ->
            var synced = false
            if (file.status != "removed" && isControlProfilePath(file.filename) && !file.rawUrl.isNullOrBlank()) {
                synced = syncRawControlProfile(file.rawUrl, file.filename, controlsDir)
                if (synced) syncedAssets++
            }
            ChangedFileInfo(
                filename = file.filename,
                status = file.status,
                additions = file.additions,
                deletions = file.deletions,
                syncedLocally = synced
            )
        }

        // Check public rolling 'latest' GitHub Release for ChiraLaunch.apk + update-manifest.json
        var apkUrl: String? = null
        var apkSize = 0L
        var manifest: UpdateManifest? = null
        try {
            val relJson = getText("https://api.github.com/repos/$cleanRepo/releases/tags/latest")
            val release = ChiraJson.instance.decodeFromString(GitHubReleaseResponse.serializer(), relJson)
            val apkAsset = release.assets.firstOrNull { it.name.equals("ChiraLaunch.apk", ignoreCase = true) }
                ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            apkUrl = apkAsset?.browserDownloadUrl
            apkSize = apkAsset?.size ?: 0L

            val manifestAsset = release.assets.firstOrNull { it.name == "update-manifest.json" }
            if (manifestAsset != null) {
                manifest = parseManifest(getText(manifestAsset.browserDownloadUrl))
            }
        } catch (_: Exception) {
            // Release may not exist until the first CI run finishes on main.
        }

        val apkMatchesLatest = manifest?.commitSha?.equals(latestSha, ignoreCase = true) == true

        RepoUpdateStatus(
            repoSlug = cleanRepo,
            branch = cleanBranch,
            installedSha = cleanInstalled,
            latestSha = latestSha,
            commitMessage = latestCommit.commit.message.lineSequence().firstOrNull().orEmpty(),
            commitAuthor = latestCommit.commit.author?.name.orEmpty(),
            commitDate = latestCommit.commit.author?.date.orEmpty(),
            commitsAhead = commitsAhead,
            hasNewCommit = hasNewCommit,
            changedFiles = changedFileInfos,
            syncedAssetCount = syncedAssets,
            apkUrl = apkUrl,
            apkSizeBytes = apkSize,
            apkSha256 = manifest?.apkSha256?.takeIf { it.isNotBlank() },
            apkBuiltForLatestCommit = apkMatchesLatest,
            manifestBuiltAt = manifest?.builtAt?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        expectedSha256: String?,
        onProgress: (Int) -> Unit
    ): ApkInstallOutcome = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return@withContext ApkInstallOutcome.NeedsInstallPermission
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "ChiraLaunch.apk")
        val partApk = File(updatesDir, "ChiraLaunch.apk.part")

        try {
            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "ChiraLaunch/0.1.0")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext ApkInstallOutcome.Failed("Download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: return@withContext ApkInstallOutcome.Failed("Empty APK response body.")
                val total = body.contentLength()
                var downloaded = 0L
                FileOutputStream(partApk).use { out ->
                    val buf = ByteArray(32 * 1024)
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            if (total > 0L) {
                                onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
            }

            if (!expectedSha256.isNullOrBlank() &&
                !HashVerifier.matches(partApk, expectedSha256, "SHA-256")
            ) {
                partApk.delete()
                return@withContext ApkInstallOutcome.Failed("SHA-256 verification failed for downloaded ChiraLaunch.apk.")
            }

            if (targetApk.exists()) targetApk.delete()
            if (!partApk.renameTo(targetApk)) {
                partApk.copyTo(targetApk, overwrite = true)
                partApk.delete()
            }

            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetApk
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            }
            ApkInstallOutcome.InstallerLaunched
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            ApkInstallOutcome.Failed(ex.message ?: "Could not install ChiraLaunch.apk.")
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun isControlProfilePath(filename: String): Boolean =
        filename.endsWith(".json", ignoreCase = true) &&
            (filename.contains("/assets/controls/") || filename.startsWith("controls/"))

    private fun syncRawControlProfile(rawUrl: String, filename: String, controlsDir: File): Boolean {
        return try {
            if (!rawUrl.startsWith("https://raw.githubusercontent.com/") &&
                !rawUrl.startsWith("https://github.com/")
            ) return false
            val text = getText(rawUrl)
            val leaf = File(filename).name
            if (!leaf.endsWith(".json", ignoreCase = true)) return false
            controlsDir.mkdirs()
            File(controlsDir, leaf).writeText(text)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun getText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "ChiraLaunch/0.1.0")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub API returned HTTP ${resp.code}")
            }
            return resp.body?.string().orEmpty()
        }
    }
}

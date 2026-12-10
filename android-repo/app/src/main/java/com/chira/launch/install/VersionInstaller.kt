package com.chira.launch.install

import com.chira.launch.game.LaunchCommandBuilder
import com.chira.launch.game.RuleEnvironment
import com.chira.launch.net.ChiraJson
import com.chira.launch.net.VersionMetadata
import com.chira.launch.net.VersionSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class VersionInstallState(
    val versionId: String = "",
    val active: Boolean = false,
    val statusText: String = "",
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null
)

class VersionInstaller(private val http: OkHttpClient) {

    private val _state = MutableStateFlow(VersionInstallState())
    val state: StateFlow<VersionInstallState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun isVersionInstalled(chiraRootDir: File, versionId: String): Boolean {
        val jar = File(chiraRootDir, "versions/$versionId/$versionId.jar")
        val json = File(chiraRootDir, "versions/$versionId/$versionId.json")
        return jar.exists() && jar.length() > 0L && json.exists()
    }

    /**
     * Runs version installation inside the application-level CoroutineScope so navigating
     * between screens (e.g. Versions -> Downloads) never cancels the download.
     */
    fun startInstall(
        appScope: CoroutineScope,
        summary: VersionSummary,
        chiraRootDir: File,
        concurrency: Int = 12,
        onLog: (String) -> Unit,
        onInstalled: suspend (VersionMetadata) -> Unit = {}
    ) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            val result = installVersion(summary, chiraRootDir, concurrency, onLog)
            result.getOrNull()?.let { meta ->
                onInstalled(meta)
            }
        }
    }

    fun cancelInstall() {
        val currentId = _state.value.versionId
        activeJob?.cancel()
        activeJob = null
        if (currentId.isNotBlank()) {
            _state.value = _state.value.copy(
                active = false,
                statusText = "Cancelled install for $currentId"
            )
        }
    }

    suspend fun installVersion(
        summary: VersionSummary,
        chiraRootDir: File,
        concurrency: Int = 12,
        onLog: (String) -> Unit
    ): Result<VersionMetadata> = withContext(Dispatchers.IO) {
        try {
            _state.value = VersionInstallState(
                versionId = summary.id,
                active = true,
                statusText = "Fetching metadata for ${summary.id}..."
            )

            val versionDir = File(chiraRootDir, "versions/${summary.id}").apply { mkdirs() }
            val jsonFile = File(versionDir, "${summary.id}.json")
            val req = Request.Builder().url(summary.url).build()
            val rawMeta = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Failed fetching version JSON (HTTP ${resp.code})")
                }
                resp.body?.string().orEmpty()
            }
            jsonFile.writeText(rawMeta)

            val meta = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), rawMeta)
            val tasksByDest = LinkedHashMap<String, DownloadTask>()
            fun enqueueTask(task: DownloadTask) {
                tasksByDest.putIfAbsent(task.destination.absolutePath, task)
            }

            // 1. Client JAR
            val clientDl = meta.downloads?.client
                ?: throw IllegalStateException("Version ${summary.id} has no client download artifact.")
            enqueueTask(
                DownloadTask(
                    id = "client-${summary.id}",
                    url = clientDl.url,
                    destination = File(versionDir, "${summary.id}.jar"),
                    expectedHash = clientDl.sha1,
                    hashAlgorithm = "SHA-1",
                    expectedSize = clientDl.size
                )
            )

            // 2. Libraries + native classifiers filtered by ARM64 Linux rules
            val env = RuleEnvironment(osName = "linux", arch = "arm64")
            val librariesRoot = File(chiraRootDir, "libraries")
            for (lib in meta.libraries) {
                for (resolved in LaunchCommandBuilder.resolveLibraryDownloads(lib, env)) {
                    enqueueTask(
                        DownloadTask(
                            id = "lib-${lib.name}-${resolved.relativePath}",
                            url = resolved.url,
                            destination = File(librariesRoot, resolved.relativePath),
                            expectedHash = resolved.sha1,
                            hashAlgorithm = "SHA-1",
                            expectedSize = resolved.size
                        )
                    )
                }
            }

            // 3. Asset Index + Hashed Asset Objects (deduplicated by object hash/path)
            val assetsRoot = File(chiraRootDir, "assets")
            meta.assetIndex?.let { idx ->
                val idxFile = File(assetsRoot, "indexes/${idx.id}.json")
                idxFile.parentFile?.mkdirs()
                if (!HashVerifier.matches(idxFile, idx.sha1, "SHA-1")) {
                    val idxReq = Request.Builder().url(idx.url).build()
                    val idxRaw = http.newCall(idxReq).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("Asset index HTTP ${resp.code}")
                        resp.body?.string().orEmpty()
                    }
                    idxFile.writeText(idxRaw)
                }
                val parsedObj = ChiraJson.instance.parseToJsonElement(idxFile.readText()).jsonObject
                val objects = parsedObj["objects"]?.jsonObject
                objects?.forEach { (_, el) ->
                    val entry = el.jsonObject
                    val hash = entry["hash"]?.jsonPrimitive?.content.orEmpty()
                    val size = entry["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (hash.length >= 2) {
                        val prefix = hash.substring(0, 2)
                        enqueueTask(
                            DownloadTask(
                                id = "asset-$hash",
                                url = "https://resources.download.minecraft.net/$prefix/$hash",
                                destination = File(assetsRoot, "objects/$prefix/$hash"),
                                expectedHash = hash,
                                hashAlgorithm = "SHA-1",
                                expectedSize = size
                            )
                        )
                    }
                }
            }

            val tasks = tasksByDest.values.toList()
            onLog("[INFO] Starting verified install for ${summary.id}: ${tasks.size} files queued ($concurrency threads).")
            val downloader = ParallelDownloader(http = http, concurrency = concurrency)
            var finalBytes = 0L
            var finalTotalBytes = tasks.sumOf { it.expectedSize.coerceAtLeast(0L) }
            downloader.downloadAll(tasks) { progress ->
                finalBytes = progress.downloadedBytes
                if (progress.totalBytes > 0L) finalTotalBytes = progress.totalBytes
                _state.value = VersionInstallState(
                    versionId = summary.id,
                    active = true,
                    statusText = "Downloading ${progress.activeFile} (${progress.completedFiles}/${progress.totalFiles})",
                    completedFiles = progress.completedFiles,
                    totalFiles = progress.totalFiles,
                    downloadedBytes = progress.downloadedBytes,
                    totalBytes = progress.totalBytes
                )
            }

            _state.value = VersionInstallState(
                versionId = summary.id,
                active = false,
                statusText = "Installed Minecraft ${summary.id} (${tasks.size} files verified)",
                completedFiles = tasks.size,
                totalFiles = tasks.size,
                downloadedBytes = finalBytes.coerceAtLeast(finalTotalBytes),
                totalBytes = finalTotalBytes
            )
            onLog("[INFO] Completed install of Minecraft ${summary.id} (${tasks.size} SHA-1 verified files).")
            Result.success(meta)
        } catch (ce: CancellationException) {
            _state.value = VersionInstallState(
                versionId = summary.id,
                active = false,
                statusText = "Cancelled install for ${summary.id}"
            )
            onLog("[WARN] Download cancelled for Minecraft ${summary.id}.")
            throw ce
        } catch (ex: Exception) {
            _state.value = VersionInstallState(
                versionId = summary.id,
                active = false,
                statusText = "Install failed: ${ex.message}",
                error = ex.message
            )
            onLog("[ERROR] Version ${summary.id} install failed: ${ex.message}")
            Result.failure(ex)
        }
    }
}

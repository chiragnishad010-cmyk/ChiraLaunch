package com.chira.launch.install

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.chira.launch.game.LaunchCommandBuilder
import com.chira.launch.game.RuleEnvironment
import com.chira.launch.net.ChiraJson
import com.chira.launch.net.VersionManifestV2
import com.chira.launch.net.VersionMetadata
import com.chira.launch.net.VersionSummary
import com.chira.launch.runtime.RuntimeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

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

class VersionInstaller(
    private val http: OkHttpClient,
    private val appContext: Context? = null
) {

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

    /**
     * Fetches Fabric or Quilt loader profile JSON for [mcVersion], resolves its parent Mojang
     * version via `inheritsFrom`, and installs all merged libraries + client + assets.
     */
    fun startInstallModLoader(
        appScope: CoroutineScope,
        mcVersion: String,
        loaderType: String, // "fabric" or "quilt"
        chiraRootDir: File,
        concurrency: Int = 12,
        onLog: (String) -> Unit,
        onInstalled: suspend (VersionMetadata, String) -> Unit = { _, _ -> }
    ) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            try {
                _state.value = VersionInstallState(
                    versionId = "$loaderType-$mcVersion",
                    active = true,
                    statusText = "Fetching $loaderType loader versions for $mcVersion..."
                )
                val metaBase = when (loaderType.lowercase()) {
                    "fabric" -> "https://meta.fabricmc.net/v2/versions/loader/$mcVersion"
                    "quilt" -> "https://meta.quiltmc.org/v3/versions/loader/$mcVersion"
                    else -> throw IllegalArgumentException("Unsupported loader: $loaderType")
                }
                val loadersRaw = withContext(Dispatchers.IO) { fetchText(metaBase) }
                val loaderArray = ChiraJson.instance.parseToJsonElement(loadersRaw).jsonArray
                if (loaderArray.isEmpty()) {
                    throw IllegalStateException("No $loaderType builds available for Minecraft $mcVersion.")
                }
                val firstEntry = loaderArray.first().jsonObject
                val loaderVersion = firstEntry["loader"]?.jsonObject?.get("version")?.jsonPrimitive?.content
                    ?: throw IllegalStateException("Could not read $loaderType loader version.")

                val profileUrl = "$metaBase/$loaderVersion/profile/json"
                val profileRaw = withContext(Dispatchers.IO) { fetchText(profileUrl) }
                val childMeta = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), profileRaw)

                val profileDir = File(chiraRootDir, "versions/${childMeta.id}").apply { mkdirs() }
                File(profileDir, "${childMeta.id}.json").writeText(profileRaw)

                val summary = VersionSummary(
                    id = childMeta.id,
                    type = childMeta.type,
                    url = profileUrl,
                    time = "",
                    releaseTime = ""
                )
                val result = installVersion(summary, chiraRootDir, concurrency, onLog)
                result.getOrNull()?.let { merged ->
                    onInstalled(merged, loaderVersion)
                }
            } catch (ce: CancellationException) {
                _state.value = VersionInstallState(
                    versionId = "$loaderType-$mcVersion",
                    active = false,
                    statusText = "Cancelled $loaderType install"
                )
                throw ce
            } catch (ex: Exception) {
                _state.value = VersionInstallState(
                    versionId = "$loaderType-$mcVersion",
                    active = false,
                    statusText = "Loader install failed: ${ex.message}",
                    error = ex.message
                )
                onLog("[ERROR] $loaderType install for $mcVersion failed: ${ex.message}")
            }
        }
    }

    fun cancelInstall() {
        val currentId = _state.value.versionId
        activeJob?.cancel()
        activeJob = null
        stopForegroundNotification()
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
            if (chiraRootDir.usableSpace in 1L until 150L * 1024L * 1024L) {
                throw IllegalStateException("Low storage: at least 150 MB free space is recommended.")
            }

            _state.value = VersionInstallState(
                versionId = summary.id,
                active = true,
                statusText = "Fetching metadata for ${summary.id}..."
            )
            updateForegroundNotification("Installing Minecraft ${summary.id}", 0, 0)

            val versionDir = File(chiraRootDir, "versions/${summary.id}").apply { mkdirs() }
            val jsonFile = File(versionDir, "${summary.id}.json")
            val rawMeta = if (jsonFile.exists() && summary.url.isBlank()) {
                jsonFile.readText()
            } else {
                fetchText(summary.url).also { jsonFile.writeText(it) }
            }

            val parsedMeta = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), rawMeta)
            val meta = resolveParentIfNeeded(parsedMeta, chiraRootDir)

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
            val nativeExtractQueue = mutableListOf<Pair<File, List<String>>>()
            for (lib in meta.libraries) {
                val resolvedList = LaunchCommandBuilder.resolveLibraryDownloads(lib, env)
                val hasNativeClassifier = !lib.natives[env.osName].isNullOrBlank()
                for (resolved in resolvedList) {
                    val destFile = File(librariesRoot, resolved.relativePath)
                    enqueueTask(
                        DownloadTask(
                            id = "lib-${lib.name}-${resolved.relativePath}",
                            url = resolved.url,
                            destination = destFile,
                            expectedHash = resolved.sha1,
                            hashAlgorithm = "SHA-1",
                            expectedSize = resolved.size
                        )
                    )
                    if (lib.extract != null || (hasNativeClassifier && resolved.relativePath.contains("natives"))) {
                        nativeExtractQueue += destFile to (lib.extract?.exclude ?: listOf("META-INF/"))
                    }
                }
            }

            // 3. Asset Index + Hashed Asset Objects (deduplicated by object hash/path)
            val assetsRoot = File(chiraRootDir, "assets")
            val legacyCopies = mutableListOf<Pair<File, File>>()
            meta.assetIndex?.let { idx ->
                val idxFile = File(assetsRoot, "indexes/${idx.id}.json")
                idxFile.parentFile?.mkdirs()
                if (!HashVerifier.matches(idxFile, idx.sha1, "SHA-1")) {
                    idxFile.writeText(fetchText(idx.url))
                }
                val parsedObj = ChiraJson.instance.parseToJsonElement(idxFile.readText()).jsonObject
                val isVirtual = parsedObj["virtual"]?.jsonPrimitive?.booleanOrNull == true
                val mapToResources = parsedObj["map_to_resources"]?.jsonPrimitive?.booleanOrNull == true
                val objects = parsedObj["objects"]?.jsonObject
                objects?.forEach { (logicalPath, el) ->
                    val entry = el.jsonObject
                    val hash = entry["hash"]?.jsonPrimitive?.content.orEmpty()
                    val size = entry["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (hash.length >= 2) {
                        val prefix = hash.substring(0, 2)
                        val objectFile = File(assetsRoot, "objects/$prefix/$hash")
                        enqueueTask(
                            DownloadTask(
                                id = "asset-$hash",
                                url = "https://resources.download.minecraft.net/$prefix/$hash",
                                destination = objectFile,
                                expectedHash = hash,
                                hashAlgorithm = "SHA-1",
                                expectedSize = size
                            )
                        )
                        if (isVirtual) {
                            legacyCopies += objectFile to safeChildFile(File(assetsRoot, "virtual/${idx.id}"), logicalPath)
                        }
                        if (mapToResources) {
                            legacyCopies += objectFile to safeChildFile(File(chiraRootDir, "resources"), logicalPath)
                        }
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
                if (progress.completedFiles == progress.totalFiles || progress.completedFiles % 25 == 0) {
                    updateForegroundNotification("Minecraft ${summary.id}", progress.completedFiles, progress.totalFiles)
                }
            }

            // 4. Extract native libraries honoring extract.exclude rules
            if (nativeExtractQueue.isNotEmpty()) {
                val nativesDir = File(versionDir, "natives").apply { mkdirs() }
                for ((jarFile, excludes) in nativeExtractQueue) {
                    if (jarFile.exists()) {
                        extractJarExcluding(jarFile, nativesDir, excludes)
                    }
                }
            }

            // 5. Materialize legacy (<1.13) virtual / map_to_resources layouts
            for ((srcObj, destPath) in legacyCopies) {
                if (srcObj.exists() && (!destPath.exists() || destPath.length() != srcObj.length())) {
                    destPath.parentFile?.mkdirs()
                    srcObj.copyTo(destPath, overwrite = true)
                }
            }

            // Resolve inferred Java version if Mojang's older JSON omitted javaVersion
            val effectiveMeta = if (meta.javaVersion == null) {
                meta.copy(
                    javaVersion = com.chira.launch.net.JavaVersionSpec(
                        majorVersion = RuntimeManager.inferRequiredJavaMajor(meta.inheritsFrom ?: meta.id)
                    )
                )
            } else {
                meta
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
            Result.success(effectiveMeta)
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
        } finally {
            stopForegroundNotification()
        }
    }

    /** Builds the sorted runtime classpath (libraries + version JAR) for launch preflight. */
    fun buildClasspath(chiraRootDir: File, versionId: String): List<File> {
        val jsonFile = File(chiraRootDir, "versions/$versionId/$versionId.json")
        if (!jsonFile.exists()) return emptyList()
        val parsed = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), jsonFile.readText())
        val parentId = parsed.inheritsFrom
        val meta = if (!parentId.isNullOrBlank()) {
            val parentJson = File(chiraRootDir, "versions/$parentId/$parentId.json")
            if (parentJson.exists()) {
                val parent = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), parentJson.readText())
                LaunchCommandBuilder.mergeVersions(parent, parsed)
            } else parsed
        } else parsed

        val env = RuleEnvironment(osName = "linux", arch = "arm64")
        val libRoot = File(chiraRootDir, "libraries")
        val cp = LinkedHashSet<File>()
        for (lib in meta.libraries) {
            if (!LaunchCommandBuilder.matchesRules(lib.rules, env)) continue
            if (!lib.natives[env.osName].isNullOrBlank() && lib.downloads?.artifact == null) continue
            val relPath = lib.downloads?.artifact?.path?.takeIf { it.isNotBlank() }
                ?: LaunchCommandBuilder.mavenCoordToPath(lib.name)
            val f = File(libRoot, relPath)
            if (f.exists()) cp += f
        }
        val clientJar = File(chiraRootDir, "versions/$versionId/$versionId.jar")
        if (clientJar.exists()) cp += clientJar
        return cp.toList()
    }

    private fun resolveParentIfNeeded(meta: VersionMetadata, chiraRootDir: File): VersionMetadata {
        val parentId = meta.inheritsFrom?.takeIf { it.isNotBlank() } ?: return meta
        val parentDir = File(chiraRootDir, "versions/$parentId").apply { mkdirs() }
        val parentJsonFile = File(parentDir, "$parentId.json")
        val parentRaw = if (parentJsonFile.exists()) {
            parentJsonFile.readText()
        } else {
            val manifestRaw = fetchText("https://launchermeta.mojang.com/mc/game/version_manifest_v2.json")
            val manifest = ChiraJson.instance.decodeFromString(VersionManifestV2.serializer(), manifestRaw)
            val parentSummary = manifest.versions.firstOrNull { it.id == parentId }
                ?: throw IllegalStateException("Parent version '$parentId' not found in Mojang manifest.")
            fetchText(parentSummary.url).also { parentJsonFile.writeText(it) }
        }
        val parentMeta = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), parentRaw)
        return LaunchCommandBuilder.mergeVersions(resolveParentIfNeeded(parentMeta, chiraRootDir), meta)
    }

    private fun extractJarExcluding(jarFile: File, destDir: File, excludes: List<String>) {
        ZipInputStream(BufferedInputStream(FileInputStream(jarFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.replace('\\', '/').trimStart('/')
                val excluded = excludes.any { prefix ->
                    val p = prefix.trimStart('/')
                    name == p || name.startsWith(p)
                }
                if (!entry.isDirectory && !excluded && name.isNotBlank()) {
                    val out = safeChildFile(destDir, name)
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                }
                zis.closeEntry()
            }
        }
    }

    private fun safeChildFile(root: File, relativePath: String): File {
        val out = File(root, relativePath.trimStart('/'))
        val canonicalRoot = root.canonicalPath
        val canonicalOut = out.canonicalPath
        if (canonicalOut != canonicalRoot && !canonicalOut.startsWith(canonicalRoot + File.separator)) {
            throw SecurityException("Blocked unsafe path: $relativePath")
        }
        return out
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "ChiraLaunch/0.1.0")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} fetching $url")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun updateForegroundNotification(title: String, progress: Int, max: Int) {
        val ctx = appContext ?: return
        runCatching {
            val intent = Intent(ctx, DownloadForegroundService::class.java).apply {
                action = DownloadForegroundService.ACTION_START
                putExtra(DownloadForegroundService.EXTRA_TITLE, title)
                putExtra(DownloadForegroundService.EXTRA_PROGRESS, progress)
                putExtra(DownloadForegroundService.EXTRA_MAX, max)
            }
            ContextCompat.startForegroundService(ctx, intent)
        }
    }

    private fun stopForegroundNotification() {
        val ctx = appContext ?: return
        runCatching {
            val intent = Intent(ctx, DownloadForegroundService::class.java).apply {
                action = DownloadForegroundService.ACTION_CANCEL
            }
            ctx.startService(intent)
        }
    }
}

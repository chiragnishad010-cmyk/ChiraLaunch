package com.chira.launch.runtime

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.chira.launch.install.HashVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class RuntimeComponentSpec(
    val id: String,
    val label: String,
    val majorVersion: Int?,
    val abi: String,
    val license: String,
    val upstreamRepo: String,
    val downloadUrl: String?,
    val pinnedSha256: String,
    val relativeBinaryPath: String,
    val targetDirName: String
)

data class RuntimeInstallUiState(
    val activeComponentId: String? = null,
    val active: Boolean = false,
    val progressPercent: Int = 0,
    val statusText: String = "",
    val error: String? = null
)

data class PreparedLaunchRuntime(
    val javaHome: File,
    val rendererId: String,
    val rendererLibName: String,
    val extraRendererDir: String?
)

sealed class LaunchReadiness {
    data object Ready : LaunchReadiness()
    data class MissingComponents(val missing: List<RuntimeComponentSpec>, val guidance: String) : LaunchReadiness()
}

/**
 * Runtime & Renderer Manager:
 * Automatically extracts bundled OpenJDK 8/17/21, LWJGL3, Caciocavallo, security patches,
 * and native PojavLauncher renderers/bridges packaged in the APK on first launch, and also
 * supports SHA-256 verified downloads/imports into `filesDir/runtimes`.
 */
class RuntimeManager(
    val runtimeRoot: File,
    private val http: OkHttpClient? = null
) {

    companion object {
        private val HEX64 = Regex("^[a-fA-F0-9]{64}$")

        fun inferRequiredJavaMajor(mcVersion: String): Int {
            val clean = mcVersion.trim()
            val mcMatch = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""").find(clean)
            if (mcMatch != null) {
                val major = mcMatch.groupValues[1].toIntOrNull() ?: 1
                val minor = mcMatch.groupValues[2].toIntOrNull() ?: 21
                val patch = mcMatch.groupValues[3].toIntOrNull() ?: 0
                if (major == 1) {
                    return when {
                        minor <= 16 -> 8
                        minor < 20 || (minor == 20 && patch <= 4) -> 17
                        else -> 21
                    }
                }
            }
            val snapMatch = Regex("""^(\d{2})w\d{2}[a-z]""").find(clean)
            if (snapMatch != null) {
                val year = snapMatch.groupValues[1].toIntOrNull() ?: 24
                return when {
                    year <= 20 -> 8
                    year <= 23 -> 17
                    else -> 21
                }
            }
            return 21
        }

        fun jreAssetDirForMajor(majorVersion: Int): String = when {
            majorVersion <= 8 -> "jre"
            majorVersion <= 17 -> "jre-new"
            else -> "jre-21"
        }

        fun pickTarballArch(supportedAbis: List<String>): String {
            val primary = supportedAbis.firstOrNull().orEmpty().lowercase()
            return when {
                primary == "x86_64" || primary == "amd64" -> "x86_64"
                else -> "arm64"
            }
        }
    }

    val catalog: List<RuntimeComponentSpec> = listOf(
        RuntimeComponentSpec(
            id = "jre-8-arm64",
            label = "OpenJDK 8 (Android arm64-v8a)",
            majorVersion = 8,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            downloadUrl = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre8-40df388/jre8-arm64-20220811-release.tar.xz",
            pinnedSha256 = "a60bd146d4340441d44b9ad384b801004a6471dab5abd0219008604695e0160c",
            relativeBinaryPath = "jre-8/bin/java",
            targetDirName = "jre-8"
        ),
        RuntimeComponentSpec(
            id = "jre-17-arm64",
            label = "OpenJDK 17 (Android arm64-v8a)",
            majorVersion = 17,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            downloadUrl = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre17-ca01427/jre17-arm64-20220817-release.tar.xz",
            pinnedSha256 = "755b34b8ffc4e050881391fc8cbafbf92ca328b966096e0eca6853ddc6315e61",
            relativeBinaryPath = "jre-17/bin/java",
            targetDirName = "jre-17"
        ),
        RuntimeComponentSpec(
            id = "jre-21-arm64",
            label = "OpenJDK 21 (Android arm64-v8a)",
            majorVersion = 21,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            downloadUrl = null,
            pinnedSha256 = "BUNDLED_IN_APK_COMPONENTS",
            relativeBinaryPath = "jre-21/bin/java",
            targetDirName = "jre-21"
        ),
        RuntimeComponentSpec(
            id = "gl4es-arm64",
            label = "GL4ES OpenGL 2.1/3.x Translator (Built-in)",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "MIT",
            upstreamRepo = "https://github.com/PojavLauncherTeam/gl4es",
            downloadUrl = null,
            pinnedSha256 = "BUNDLED_IN_APK_JNILIBS",
            relativeBinaryPath = "renderers/gl4es/libgl4es_114.so",
            targetDirName = "renderers/gl4es"
        ),
        RuntimeComponentSpec(
            id = "ltw-arm64",
            label = "LTW OpenGL ES 3.x Translator (Built-in)",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-3.0",
            upstreamRepo = "https://github.com/PojavLauncherTeam/PojavLauncher",
            downloadUrl = null,
            pinnedSha256 = "BUNDLED_IN_APK_JNILIBS",
            relativeBinaryPath = "renderers/ltw/libltw.so",
            targetDirName = "renderers/ltw"
        ),
        RuntimeComponentSpec(
            id = "mobileglues-arm64",
            label = "MobileGlues OpenGL 4.0+ Translator (Optional)",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-2.1",
            upstreamRepo = "https://github.com/MobileGL-Dev/MobileGlues-release",
            downloadUrl = "https://github.com/MobileGL-Dev/MobileGlues-release/releases/download/V2.0.1.1/MobileGlues_2.0.1.1.apk",
            pinnedSha256 = "63dce6e928b4089f3efcac972bd930efe508fa7ea9ca8ead5d6900bcbd6f76a0",
            relativeBinaryPath = "renderers/mobileglues/libmobileglues.so",
            targetDirName = "renderers/mobileglues"
        ),
        RuntimeComponentSpec(
            id = "glfw-bridge-arm64",
            label = "Android GLFW Surface & Input Bridge (Built-in)",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-3.0",
            upstreamRepo = "https://github.com/PojavLauncherTeam/PojavLauncher",
            downloadUrl = null,
            pinnedSha256 = "BUNDLED_IN_APK_JNILIBS",
            relativeBinaryPath = "renderers/bridge/libpojavexec.so",
            targetDirName = "renderers/bridge"
        )
    )

    private val _installState = MutableStateFlow(RuntimeInstallUiState())
    val installState: StateFlow<RuntimeInstallUiState> = _installState.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun resolveBinaryFile(spec: RuntimeComponentSpec, nativeLibraryDir: String? = null): File? {
        val privateFile = File(runtimeRoot, spec.relativeBinaryPath)
        if (privateFile.exists() && privateFile.length() > 0L) return privateFile
        if (spec.majorVersion != null) {
            // Check valid libjvm.so inside targetDir in case tarball unpacked libs cleanly
            val homeDir = File(runtimeRoot, spec.targetDirName)
            if (isValidJreHome(homeDir)) return File(homeDir, "bin/java")
        }
        if (nativeLibraryDir != null && spec.relativeBinaryPath.endsWith(".so")) {
            val soName = File(spec.relativeBinaryPath).name
            val bundled = File(nativeLibraryDir, soName)
            if (bundled.exists() && bundled.length() > 0L) return bundled
        }
        return null
    }

    fun isValidJreHome(homeDir: File): Boolean {
        if (!homeDir.isDirectory) return false
        val candidates = listOf(
            File(homeDir, "lib/aarch64/server/libjvm.so"),
            File(homeDir, "lib/aarch64/client/libjvm.so"),
            File(homeDir, "lib/amd64/server/libjvm.so"),
            File(homeDir, "lib/server/libjvm.so"),
            File(homeDir, "lib/client/libjvm.so")
        )
        return candidates.any { it.exists() && it.length() > 0L }
    }

    fun isBundledInApk(context: Context, spec: RuntimeComponentSpec, nativeLibraryDir: String? = null): Boolean {
        if (spec.relativeBinaryPath.endsWith(".so")) {
            val libDir = nativeLibraryDir ?: context.applicationInfo.nativeLibraryDir
            return !libDir.isNullOrBlank() && File(libDir, File(spec.relativeBinaryPath).name).exists()
        }
        val major = spec.majorVersion ?: return false
        val assetPath = "components/${jreAssetDirForMajor(major)}"
        return try {
            val items = context.assets.list(assetPath).orEmpty()
            items.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun isInstalled(
        spec: RuntimeComponentSpec,
        nativeLibraryDir: String? = null,
        context: Context? = null
    ): Boolean {
        if (resolveBinaryFile(spec, nativeLibraryDir) != null) return true
        if (context != null && isBundledInApk(context, spec, nativeLibraryDir)) return true
        return false
    }

    fun hasNativeJniBridgeInApk(nativeLibraryDir: String?): Boolean {
        if (nativeLibraryDir.isNullOrBlank()) return false
        return File(nativeLibraryDir, "libpojavexec.so").exists()
    }

    fun checkReadiness(
        requiredJavaMajor: Int,
        rendererId: String,
        nativeLibraryDir: String? = null,
        context: Context? = null
    ): LaunchReadiness {
        val jreSpec = catalog.firstOrNull { it.majorVersion == requiredJavaMajor }
            ?: catalog.first { it.majorVersion == 21 }
        val requestedRenderer = catalog.firstOrNull { it.id.startsWith(rendererId) }
            ?: catalog.first { it.id == "gl4es-arm64" }
        // If user selected optional mobileglues before downloading it, fall back to built-in gl4es if present
        val rendererSpec = if (!isInstalled(requestedRenderer, nativeLibraryDir, context)) {
            val fallbackGl4es = catalog.first { it.id == "gl4es-arm64" }
            if (isInstalled(fallbackGl4es, nativeLibraryDir, context)) fallbackGl4es else requestedRenderer
        } else {
            requestedRenderer
        }
        val bridgeSpec = catalog.first { it.id == "glfw-bridge-arm64" }

        val missing = listOf(jreSpec, rendererSpec, bridgeSpec).filterNot {
            isInstalled(it, nativeLibraryDir, context)
        }
        if (missing.isEmpty()) return LaunchReadiness.Ready

        val names = missing.joinToString(", ") { it.label }
        return LaunchReadiness.MissingComponents(
            missing = missing,
            guidance = "Missing required native runtime components (Java $requiredJavaMajor, $rendererId): $names. " +
                "Build ChiraLaunch.apk via GitHub Actions to auto-bundle runtimes, or install manually in Runtimes."
        )
    }

    /**
     * Ensures OpenJDK ([requiredJavaMajor]), LWJGL3, Caciocavallo, security policies, and resolv.conf
     * are extracted from APK assets into `filesDir/runtimes` once (stamp-checked), and resolves
     * active renderer settings with seamless fallback to bundled GL4ES.
     */
    suspend fun ensureReadyForLaunch(
        context: Context,
        requiredJavaMajor: Int,
        preferredRendererId: String,
        onStatus: (String) -> Unit = {}
    ): PreparedLaunchRuntime = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val nativeLibDir = appContext.applicationInfo.nativeLibraryDir
        val jreSpec = catalog.firstOrNull { it.majorVersion == requiredJavaMajor }
            ?: catalog.first { it.majorVersion == 21 }
        val jreDestDir = File(runtimeRoot, jreSpec.targetDirName)

        if (!isValidJreHome(jreDestDir) && isBundledInApk(appContext, jreSpec, nativeLibDir)) {
            onStatus("Extracting bundled OpenJDK $requiredJavaMajor runtime (first launch only)...")
            extractBundledJre(appContext, requiredJavaMajor, jreDestDir)
        } else if (isBundledInApk(appContext, jreSpec, nativeLibDir)) {
            // Re-extract only if APK bundled component version changed
            val assetDir = "components/${jreAssetDirForMajor(requiredJavaMajor)}"
            val bundledVersion = readAssetTextOrNull(appContext, "$assetDir/version")?.trim().orEmpty()
            val stampFile = File(jreDestDir, ".chira_version")
            val stampedVersion = if (stampFile.exists()) stampFile.readText().trim() else ""
            if (bundledVersion.isNotEmpty() && stampedVersion != bundledVersion) {
                onStatus("Updating OpenJDK $requiredJavaMajor runtime...")
                extractBundledJre(appContext, requiredJavaMajor, jreDestDir)
            }
        }

        // Extract auxiliary PojavLauncher Java bridge components if bundled in assets/components/
        listOf("lwjgl3", "caciocavallo", "caciocavallo17", "security", "arc_dns_injector").forEach { comp ->
            extractBundledDirectoryIfChanged(appContext, "components/$comp", File(runtimeRoot, comp))
        }

        ensureResolvConf(appContext)

        if (!isValidJreHome(jreDestDir)) {
            throw IllegalStateException(
                "OpenJDK $requiredJavaMajor is not installed or bundled. " +
                    "Rebuild via GitHub Actions or install OpenJDK $requiredJavaMajor in Runtimes."
            )
        }

        val mobileGluesFile = File(runtimeRoot, "renderers/mobileglues/libmobileglues.so")
        val hasGl4es = File(nativeLibDir, "libgl4es_114.so").exists() ||
            File(runtimeRoot, "renderers/gl4es/libgl4es_114.so").exists()
        val hasLtw = File(nativeLibDir, "libltw.so").exists() ||
            File(runtimeRoot, "renderers/ltw/libltw.so").exists()

        val resolvedRenderer = when {
            preferredRendererId == "mobileglues" && mobileGluesFile.exists() ->
                Triple("mobileglues", "libmobileglues.so", mobileGluesFile.parentFile?.absolutePath)
            preferredRendererId == "ltw" && hasLtw -> {
                val custom = File(runtimeRoot, "renderers/ltw/libltw.so")
                Triple("ltw", "libltw.so", if (custom.exists()) custom.parent else null)
            }
            hasGl4es -> {
                val custom = File(runtimeRoot, "renderers/gl4es/libgl4es_114.so")
                Triple("gl4es", "libgl4es_114.so", if (custom.exists()) custom.parent else null)
            }
            hasLtw -> Triple("ltw", "libltw.so", null)
            else -> Triple("gl4es", "libgl4es_114.so", null)
        }

        PreparedLaunchRuntime(
            javaHome = jreDestDir,
            rendererId = resolvedRenderer.first,
            rendererLibName = resolvedRenderer.second,
            extraRendererDir = resolvedRenderer.third
        )
    }

    private fun extractBundledJre(context: Context, majorVersion: Int, destDir: File) {
        val assetDir = "components/${jreAssetDirForMajor(majorVersion)}"
        val entries = context.assets.list(assetDir)?.toSet()
            ?: throw IllegalStateException("Bundled runtime $assetDir not found in APK assets.")

        val tmpExtract = File(runtimeRoot, ".tmp_extract_${destDir.name}").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            if ("universal.tar.xz" in entries) {
                context.assets.open("$assetDir/universal.tar.xz").use { raw ->
                    extractXzTarStream(raw, tmpExtract)
                }
            }
            val arch = pickTarballArch(Build.SUPPORTED_ABIS.toList())
            val binName = when {
                "bin-$arch.tar.xz" in entries -> "bin-$arch.tar.xz"
                "bin-arm64.tar.xz" in entries -> "bin-arm64.tar.xz"
                else -> entries.firstOrNull { it.startsWith("bin-") && it.endsWith(".tar.xz") }
            }
            if (binName != null) {
                context.assets.open("$assetDir/$binName").use { raw ->
                    extractXzTarStream(raw, tmpExtract)
                }
            }
            // Fallback for single tarball/zip if upstream format differs
            if (!isValidJreHome(tmpExtract)) {
                entries.filter { it.endsWith(".tar.xz") && it != "universal.tar.xz" && it != binName }
                    .forEach { extra ->
                        context.assets.open("$assetDir/$extra").use { raw ->
                            extractXzTarStream(raw, tmpExtract)
                        }
                    }
            }

            if (!isValidJreHome(tmpExtract)) {
                throw IllegalStateException("Extracted bundled runtime $assetDir did not contain libjvm.so")
            }

            File(tmpExtract, "bin").listFiles()?.forEach { it.setExecutable(true) }
            val jsp = findFileNamed(tmpExtract, "jspawnhelper")
            jsp?.setExecutable(true)

            val versionTag = readAssetTextOrNull(context, "$assetDir/version")?.trim() ?: "bundled-1"
            File(tmpExtract, ".chira_version").writeText(versionTag)

            destDir.deleteRecursively()
            if (!tmpExtract.renameTo(destDir)) {
                tmpExtract.copyRecursively(destDir, overwrite = true)
                tmpExtract.deleteRecursively()
            }
            File(destDir, "bin").listFiles()?.forEach { it.setExecutable(true) }
            findFileNamed(destDir, "jspawnhelper")?.setExecutable(true)
        } finally {
            if (tmpExtract.exists()) tmpExtract.deleteRecursively()
        }
    }

    private fun extractBundledDirectoryIfChanged(context: Context, assetSubpath: String, destDir: File) {
        val entries = try {
            context.assets.list(assetSubpath).orEmpty()
        } catch (_: Exception) {
            emptyArray()
        }
        if (entries.isEmpty()) return

        val versionTag = readAssetTextOrNull(context, "$assetSubpath/version")?.trim() ?: "bundled-1"
        val stampFile = File(destDir, ".chira_version")
        if (destDir.isDirectory && stampFile.exists() && stampFile.readText().trim() == versionTag) {
            return
        }

        destDir.deleteRecursively()
        destDir.mkdirs()
        copyAssetTree(context, assetSubpath, destDir)
        stampFile.writeText(versionTag)
    }

    private fun copyAssetTree(context: Context, assetPath: String, destDir: File) {
        val children = context.assets.list(assetPath).orEmpty()
        for (name in children) {
            val childAsset = "$assetPath/$name"
            val subChildren = context.assets.list(childAsset).orEmpty()
            val out = safeResolve(destDir, name)
            if (subChildren.isNotEmpty()) {
                out.mkdirs()
                copyAssetTree(context, childAsset, out)
            } else if (name.endsWith(".tar.xz")) {
                context.assets.open(childAsset).use { raw ->
                    extractXzTarStream(raw, destDir)
                }
            } else {
                out.parentFile?.mkdirs()
                context.assets.open(childAsset).use { input ->
                    FileOutputStream(out).use { fos -> input.copyTo(fos) }
                }
            }
        }
    }

    private fun ensureResolvConf(context: Context) {
        val out = File(runtimeRoot, "resolv.conf")
        if (out.exists() && out.length() > 0L) return
        val bundled = try {
            context.assets.open("resolv.conf").use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
        out.parentFile?.mkdirs()
        if (bundled != null && bundled.isNotEmpty()) {
            out.writeBytes(bundled)
        } else {
            out.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        }
    }

    private fun readAssetTextOrNull(context: Context, assetPath: String): String? = try {
        context.assets.open(assetPath).bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    }

    private fun findFileNamed(root: File, name: String): File? {
        val files = root.listFiles() ?: return null
        for (f in files) {
            if (f.isFile && f.name == name) return f
            if (f.isDirectory) {
                val found = findFileNamed(f, name)
                if (found != null) return found
            }
        }
        return null
    }

    private fun extractXzTarStream(raw: java.io.InputStream, destDir: File) {
        BufferedInputStream(raw).use { bis ->
            XZCompressorInputStream(bis).use { xzis ->
                TarArchiveInputStream(xzis).use { tais ->
                    extractTarToDir(tais, destDir)
                }
            }
        }
    }

    fun cancelActiveTask() {
        activeJob?.cancel()
        activeJob = null
        _installState.value = RuntimeInstallUiState(
            active = false,
            statusText = "Runtime installation cancelled."
        )
    }

    fun startDownloadComponent(
        appScope: CoroutineScope,
        spec: RuntimeComponentSpec,
        onLog: (String) -> Unit
    ) {
        val url = spec.downloadUrl
        val client = http
        if (url.isNullOrBlank() || client == null) {
            _installState.value = RuntimeInstallUiState(
                activeComponentId = spec.id,
                active = false,
                statusText = "${spec.label} is built into ChiraLaunch.apk or requires Import File.",
                error = null
            )
            return
        }
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch {
            _installState.value = RuntimeInstallUiState(
                activeComponentId = spec.id,
                active = true,
                progressPercent = 0,
                statusText = "Downloading ${spec.label}..."
            )
            try {
                installFromUrl(spec, url, client, onLog)
                _installState.value = RuntimeInstallUiState(
                    activeComponentId = spec.id,
                    active = false,
                    progressPercent = 100,
                    statusText = "Installed & verified ${spec.label}."
                )
                onLog("[INFO] Installed runtime component ${spec.label} (${spec.relativeBinaryPath}).")
            } catch (ce: CancellationException) {
                _installState.value = RuntimeInstallUiState(active = false, statusText = "Download cancelled.")
                throw ce
            } catch (ex: Exception) {
                _installState.value = RuntimeInstallUiState(
                    activeComponentId = spec.id,
                    active = false,
                    statusText = "Failed: ${ex.message}",
                    error = ex.message
                )
                onLog("[ERROR] Runtime install failed for ${spec.label}: ${ex.message}")
            }
        }
    }

    fun startImportLocalPackage(
        appScope: CoroutineScope,
        context: Context,
        uri: Uri,
        spec: RuntimeComponentSpec,
        onLog: (String) -> Unit
    ) {
        if (activeJob?.isActive == true) return
        val appContext = context.applicationContext
        activeJob = appScope.launch {
            _installState.value = RuntimeInstallUiState(
                activeComponentId = spec.id,
                active = true,
                progressPercent = 15,
                statusText = "Importing package for ${spec.label}..."
            )
            try {
                installFromLocalUri(appContext, uri, spec)
                _installState.value = RuntimeInstallUiState(
                    activeComponentId = spec.id,
                    active = false,
                    progressPercent = 100,
                    statusText = "Imported ${spec.label} successfully."
                )
                onLog("[INFO] Imported local package for ${spec.label}.")
            } catch (ce: CancellationException) {
                _installState.value = RuntimeInstallUiState(active = false, statusText = "Import cancelled.")
                throw ce
            } catch (ex: Exception) {
                _installState.value = RuntimeInstallUiState(
                    activeComponentId = spec.id,
                    active = false,
                    statusText = "Import failed: ${ex.message}",
                    error = ex.message
                )
                onLog("[ERROR] Runtime import failed for ${spec.label}: ${ex.message}")
            }
        }
    }

    fun deleteComponent(spec: RuntimeComponentSpec) {
        if (spec.majorVersion != null) {
            File(runtimeRoot, spec.targetDirName).deleteRecursively()
        } else {
            File(runtimeRoot, spec.relativeBinaryPath).delete()
        }
    }

    private suspend fun installFromUrl(
        spec: RuntimeComponentSpec,
        url: String,
        client: OkHttpClient,
        onLog: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val cacheDir = File(runtimeRoot, ".downloads").apply { mkdirs() }
        val fileName = url.substringAfterLast('/').ifBlank { "${spec.id}.pkg" }
        val partFile = File(cacheDir, "$fileName.part")
        val targetFile = File(cacheDir, fileName)

        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "ChiraLaunch/0.1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} downloading ${spec.label}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty response body")
                val total = body.contentLength()
                var downloaded = 0L
                FileOutputStream(partFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            if (total > 0L) {
                                val pct = ((downloaded * 85L) / total).toInt().coerceIn(0, 85)
                                _installState.value = _installState.value.copy(
                                    progressPercent = pct,
                                    statusText = "Downloading ${spec.label} ($pct%)"
                                )
                            }
                        }
                    }
                }
            }

            if (HEX64.matches(spec.pinnedSha256) &&
                !HashVerifier.matches(partFile, spec.pinnedSha256, "SHA-256")
            ) {
                partFile.delete()
                throw IllegalStateException("SHA-256 verification failed for ${spec.label}")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            _installState.value = _installState.value.copy(
                progressPercent = 90,
                statusText = "Extracting ${spec.label}..."
            )
            onLog("[INFO] Extracting ${targetFile.name} for ${spec.label}...")
            unpackArchiveForSpec(targetFile, fileName, spec)
        } finally {
            partFile.delete()
            targetFile.delete()
        }
    }

    private suspend fun installFromLocalUri(
        context: Context,
        uri: Uri,
        spec: RuntimeComponentSpec
    ) = withContext(Dispatchers.IO) {
        val displayName = queryFileName(context, uri) ?: "${spec.id}.pkg"
        val cacheDir = File(runtimeRoot, ".imports").apply { mkdirs() }
        val tempFile = File(cacheDir, displayName)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Could not open selected file.")

            unpackArchiveForSpec(tempFile, displayName, spec)
        } finally {
            tempFile.delete()
        }
    }

    private fun unpackArchiveForSpec(archiveFile: File, fileName: String, spec: RuntimeComponentSpec) {
        val lower = fileName.lowercase()
        val destDir = File(runtimeRoot, spec.targetDirName)

        if (lower.endsWith(".so")) {
            val outFile = File(runtimeRoot, spec.relativeBinaryPath)
            outFile.parentFile?.mkdirs()
            archiveFile.copyTo(outFile, overwrite = true)
            outFile.setExecutable(true)
            return
        }

        if (spec.relativeBinaryPath.endsWith(".so")) {
            val expectedSoName = File(spec.relativeBinaryPath).name
            destDir.mkdirs()
            var extractedExpected = false
            ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val norm = entry.name.replace('\\', '/')
                        val isArm64So = norm.startsWith("lib/arm64-v8a/") && norm.endsWith(".so")
                        val isExactName = norm == expectedSoName || norm.endsWith("/$expectedSoName")
                        if (isArm64So || isExactName) {
                            val leaf = File(norm).name
                            val outFile = safeResolve(destDir, leaf)
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { out -> zis.copyTo(out) }
                            outFile.setExecutable(true)
                            if (leaf == expectedSoName) extractedExpected = true
                        }
                    }
                    zis.closeEntry()
                }
            }
            if (!extractedExpected) {
                throw IllegalStateException("Archive did not contain arm64-v8a/$expectedSoName.")
            }
            return
        }

        destDir.deleteRecursively()
        destDir.mkdirs()

        when {
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> {
                BufferedInputStream(FileInputStream(archiveFile)).use { bis ->
                    XZCompressorInputStream(bis).use { xzis ->
                        TarArchiveInputStream(xzis).use { tais ->
                            extractTarToDir(tais, destDir)
                        }
                    }
                }
            }
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                BufferedInputStream(FileInputStream(archiveFile)).use { bis ->
                    GzipCompressorInputStream(bis).use { gzis ->
                        TarArchiveInputStream(gzis).use { tais ->
                            extractTarToDir(tais, destDir)
                        }
                    }
                }
            }
            lower.endsWith(".zip") || lower.endsWith(".jar") -> {
                ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val clean = entry.name.trimStart('/').removePrefix("./")
                        if (clean.isNotBlank()) {
                            val out = safeResolve(destDir, clean)
                            if (entry.isDirectory) {
                                out.mkdirs()
                            } else {
                                out.parentFile?.mkdirs()
                                FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }
            else -> throw IllegalStateException("Unsupported archive format: $fileName (use .tar.xz, .tar.gz, .zip, .apk, or .so).")
        }

        normalizeExtractedJreLayout(destDir, spec)
    }

    private fun extractTarToDir(tais: TarArchiveInputStream, destDir: File) {
        var entry: TarArchiveEntry? = tais.nextEntry
        while (entry != null) {
            val clean = entry.name.trimStart('/').removePrefix("./")
            if (clean.isNotBlank() && clean != ".") {
                val out = safeResolve(destDir, clean)
                if (entry.isDirectory) {
                    out.mkdirs()
                } else if (!entry.isSymbolicLink && !entry.isLink) {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { fos -> tais.copyTo(fos) }
                    if ((entry.mode and 0b001_000_000) != 0) {
                        out.setExecutable(true)
                    }
                }
            }
            entry = tais.nextEntry
        }
    }

    private fun normalizeExtractedJreLayout(destDir: File, spec: RuntimeComponentSpec) {
        val expected = File(runtimeRoot, spec.relativeBinaryPath)
        if (!expected.exists()) {
            val children = destDir.listFiles()?.filter { it.isDirectory }.orEmpty()
            if (children.size == 1 && File(children.first(), "bin/java").exists()) {
                val nestedRoot = children.first()
                nestedRoot.listFiles()?.forEach { child ->
                    val target = File(destDir, child.name)
                    if (!child.renameTo(target)) {
                        child.copyRecursively(target, overwrite = true)
                        child.deleteRecursively()
                    }
                }
                nestedRoot.deleteRecursively()
            }
        }
        if (!expected.exists() && !isValidJreHome(destDir)) {
            destDir.deleteRecursively()
            throw IllegalStateException("Package did not contain expected binary (${spec.relativeBinaryPath}).")
        }
        File(destDir, "bin").listFiles()?.forEach { it.setExecutable(true) }
    }

    private fun safeResolve(destDir: File, relativePath: String): File {
        val outFile = File(destDir, relativePath)
        val canonicalDest = destDir.canonicalPath
        val canonicalOut = outFile.canonicalPath
        if (canonicalOut != canonicalDest && !canonicalOut.startsWith(canonicalDest + File.separator)) {
            throw SecurityException("Blocked unsafe archive path: $relativePath")
        }
        return outFile
    }

    private fun queryFileName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}

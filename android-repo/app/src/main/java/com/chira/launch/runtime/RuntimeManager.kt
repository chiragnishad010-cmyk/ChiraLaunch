package com.chira.launch.runtime

import android.content.Context
import android.net.Uri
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
import java.io.InputStream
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

sealed class LaunchReadiness {
    data object Ready : LaunchReadiness()
    data class MissingComponents(val missing: List<RuntimeComponentSpec>, val guidance: String) : LaunchReadiness()
}

/**
 * Strategy (b) Runtime & Renderer Manager:
 * Installs, SHA-256 verifies, and tracks Android bionic OpenJDK and OpenGL translators
 * inside app-private storage (`filesDir/runtimes`). Also detects native JNI shared
 * libraries bundled in `nativeLibraryDir`.
 */
class RuntimeManager(
    private val runtimeRoot: File,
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
            downloadUrl = null, // Import .tar.xz/.zip from phone storage until upstream tags a stable release
            pinnedSha256 = "IMPORT_OR_BUILD_ANDROID_JRE21_TAR_XZ",
            relativeBinaryPath = "jre-21/bin/java",
            targetDirName = "jre-21"
        ),
        RuntimeComponentSpec(
            id = "mobileglues-arm64",
            label = "MobileGlues OpenGL 4.0+ Translator",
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
            id = "gl4es-arm64",
            label = "GL4ES OpenGL 2.1/3.x Translator",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "MIT",
            upstreamRepo = "https://github.com/PojavLauncherTeam/gl4es",
            downloadUrl = null, // Import libgl4es_114.so or PojavLauncher.apk/.zip
            pinnedSha256 = "IMPORT_LIBGL4ES_114_SO_OR_APK",
            relativeBinaryPath = "renderers/gl4es/libgl4es_114.so",
            targetDirName = "renderers/gl4es"
        ),
        RuntimeComponentSpec(
            id = "glfw-bridge-arm64",
            label = "Android GLFW Surface & Input Bridge",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-3.0",
            upstreamRepo = "https://github.com/PojavLauncherTeam/PojavLauncher",
            downloadUrl = null, // Requires JNI bridge (.so) compiled with Android NDK into APK jniLibs
            pinnedSha256 = "REQUIRES_NDK_JNI_SURFACE_BRIDGE",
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
        if (nativeLibraryDir != null && spec.relativeBinaryPath.endsWith(".so")) {
            val soName = File(spec.relativeBinaryPath).name
            val bundled = File(nativeLibraryDir, soName)
            if (bundled.exists() && bundled.length() > 0L) return bundled
        }
        return null
    }

    fun isInstalled(spec: RuntimeComponentSpec, nativeLibraryDir: String? = null): Boolean {
        return resolveBinaryFile(spec, nativeLibraryDir) != null
    }

    fun hasNativeJniBridgeInApk(nativeLibraryDir: String?): Boolean {
        if (nativeLibraryDir.isNullOrBlank()) return false
        return File(nativeLibraryDir, "libpojavexec.so").exists()
    }

    fun checkReadiness(
        requiredJavaMajor: Int,
        rendererId: String,
        nativeLibraryDir: String? = null
    ): LaunchReadiness {
        val jreSpec = catalog.firstOrNull { it.majorVersion == requiredJavaMajor }
            ?: catalog.first { it.majorVersion == 21 }
        val rendererSpec = catalog.firstOrNull { it.id.startsWith(rendererId) }
            ?: catalog.first { it.id == "mobileglues-arm64" }
        val bridgeSpec = catalog.first { it.id == "glfw-bridge-arm64" }

        val missing = listOf(jreSpec, rendererSpec, bridgeSpec).filterNot { isInstalled(it, nativeLibraryDir) }
        if (missing.isEmpty()) return LaunchReadiness.Ready

        val names = missing.joinToString(", ") { it.label }
        return LaunchReadiness.MissingComponents(
            missing = missing,
            guidance = "Missing required native runtime components (Java $requiredJavaMajor, $rendererId): $names. " +
                "Open the Runtimes screen to download or import OpenJDK & renderer packages into ${runtimeRoot.absolutePath}."
        )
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
                statusText = "Use Import File for ${spec.label}.",
                error = "No direct upstream package URL for ${spec.label}."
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
            // APK or ZIP containing lib/arm64-v8a/*.so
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

        // JRE tarball (.tar.xz / .tar.gz) or .zip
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

    /**
     * Handles tarballs/zips that wrap files in a single top-level folder (e.g. `jdk-21.0.2/bin/java`)
     * by promoting contents so `destDir/bin/java` exists at the expected path.
     */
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
        if (!expected.exists()) {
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

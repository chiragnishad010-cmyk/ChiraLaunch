package com.chira.launch.mods

import com.chira.launch.install.HashVerifier
import com.chira.launch.net.ChiraJson
import com.chira.launch.net.ModrinthSearchResponse
import com.chira.launch.net.ModrinthVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class ModrinthClient(private val http: OkHttpClient) {

    suspend fun searchMods(
        query: String,
        gameVersion: String? = null,
        loader: String? = null,
        limit: Int = 20,
        offset: Int = 0
    ): ModrinthSearchResponse = withContext(Dispatchers.IO) {
        val facets = mutableListOf("""["project_type:mod"]""")
        if (!gameVersion.isNullOrBlank()) {
            facets += """["versions:${gameVersion.trim()}"]"""
        }
        if (!loader.isNullOrBlank() && loader != "vanilla") {
            facets += """["categories:${loader.trim()}"]"""
        }
        val url = "https://api.modrinth.com/v2/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("facets", "[${facets.joinToString(",")}]")
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .addQueryParameter("offset", offset.coerceAtLeast(0).toString())
            .build()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "ChiraLaunch/0.1.0 (https://github.com/chiragnishad010-cmyk/ChiraLaunch)")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Modrinth search failed (HTTP ${resp.code}).")
            }
            ChiraJson.instance.decodeFromString(
                ModrinthSearchResponse.serializer(),
                resp.body?.string().orEmpty()
            )
        }
    }

    suspend fun getProjectVersions(
        projectId: String,
        gameVersion: String? = null,
        loader: String? = null
    ): List<ModrinthVersion> = withContext(Dispatchers.IO) {
        val builder = "https://api.modrinth.com/v2/project/${projectId.trim()}/version"
            .toHttpUrl()
            .newBuilder()
        if (!gameVersion.isNullOrBlank()) {
            builder.addQueryParameter("game_versions", """["${gameVersion.trim()}"]""")
        }
        if (!loader.isNullOrBlank() && loader != "vanilla") {
            builder.addQueryParameter("loaders", """["${loader.trim()}"]""")
        }
        val req = Request.Builder()
            .url(builder.build())
            .header("User-Agent", "ChiraLaunch/0.1.0 (https://github.com/chiragnishad010-cmyk/ChiraLaunch)")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Modrinth versions lookup failed (HTTP ${resp.code}).")
            }
            ChiraJson.instance.decodeFromString(
                ListSerializer(ModrinthVersion.serializer()),
                resp.body?.string().orEmpty()
            )
        }
    }

    suspend fun installLatestCompatibleMod(
        projectId: String,
        gameVersion: String?,
        loader: String?,
        modsDir: File
    ): File = withContext(Dispatchers.IO) {
        var versions = getProjectVersions(projectId, gameVersion, loader)
        if (versions.isEmpty() && !gameVersion.isNullOrBlank()) {
            versions = getProjectVersions(projectId, gameVersion, null)
        }
        if (versions.isEmpty()) {
            versions = getProjectVersions(projectId, null, null)
        }
        val selected = versions.firstOrNull()
            ?: throw IllegalStateException("No downloadable files found for this mod.")
        val fileSpec = selected.files.firstOrNull { it.primary }
            ?: selected.files.firstOrNull()
            ?: throw IllegalStateException("Modrinth version ${selected.versionNumber} has no files.")

        modsDir.mkdirs()
        val safeName = File(fileSpec.filename).name
        val dest = File(modsDir, safeName)
        val part = File(modsDir, "$safeName.part")

        val req = Request.Builder()
            .url(fileSpec.url)
            .header("User-Agent", "ChiraLaunch/0.1.0 (https://github.com/chiragnishad010-cmyk/ChiraLaunch)")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Mod download failed (HTTP ${resp.code}).")
            }
            val body = resp.body ?: throw IllegalStateException("Empty mod response body.")
            FileOutputStream(part).use { out ->
                body.byteStream().use { input -> input.copyTo(out) }
            }
        }

        val sha512 = fileSpec.hashes.sha512
        val sha1 = fileSpec.hashes.sha1
        val hashOk = when {
            sha512.isNotBlank() -> HashVerifier.matches(part, sha512, "SHA-512")
            sha1.isNotBlank() -> HashVerifier.matches(part, sha1, "SHA-1")
            else -> true
        }
        if (!hashOk) {
            part.delete()
            throw IllegalStateException("Hash verification failed for $safeName")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
        dest
    }
}

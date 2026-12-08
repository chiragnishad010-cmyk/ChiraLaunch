package com.chira.launch.mods

import com.chira.launch.net.ChiraJson
import com.chira.launch.net.ModrinthSearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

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
            facets += """["versions:$gameVersion"]"""
        }
        if (!loader.isNullOrBlank() && loader != "vanilla") {
            facets += """["categories:$loader"]"""
        }
        val url = "https://api.modrinth.com/v2/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("facets", "[${facets.joinToString(",")}]")
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .addQueryParameter("offset", offset.coerceAtLeast(0).toString())
            .build()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "ChiraLaunch/0.1.0 (https://github.com/chira/ChiraLaunch)")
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
}

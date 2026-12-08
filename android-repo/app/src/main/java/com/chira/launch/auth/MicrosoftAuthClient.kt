package com.chira.launch.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed class AuthFailure(override val message: String) : Exception(message) {
    data object MissingClientId : AuthFailure(
        "Microsoft login requires an Azure Client ID. Add AZURE_CLIENT_ID in GitHub repository secrets or set an override in Settings."
    )
    data object NoXboxAccount : AuthFailure(
        "This Microsoft account does not have an Xbox profile yet. Sign in once at xbox.com to create one."
    )
    data object ChildAccount : AuthFailure(
        "Child or teen account detected (XErr 2148916238). Add this account to a Microsoft Family group with gaming permissions."
    )
    data object RegionRestricted : AuthFailure(
        "Xbox Live is unavailable in this account's region (XErr 2148916235)."
    )
    data object NoMinecraftLicense : AuthFailure(
        "No Minecraft Java Edition license was found on this account (/entitlements/mcstore)."
    )
    data object UnapprovedAzureApp : AuthFailure(
        "Azure app registration is not approved for the Minecraft Services API. See README for Mojang approval steps."
    )
    class NetworkOrApi(detail: String) : AuthFailure(detail)
}

@Serializable
data class DeviceCodePrompt(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresIn: Int = 900,
    val interval: Int = 5,
    val message: String = ""
)

@Serializable
private data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

@Serializable
private data class XblResponse(
    @SerialName("Token") val token: String? = null,
    @SerialName("XErr") val xErr: Long? = null,
    @SerialName("DisplayClaims") val displayClaims: XblDisplayClaims? = null
)

@Serializable
private data class XblDisplayClaims(
    val xui: List<XuiEntry> = emptyList()
)

@Serializable
private data class XuiEntry(val uhs: String)

@Serializable
private data class MinecraftLoginResponse(
    @SerialName("access_token") val accessToken: String
)

@Serializable
private data class EntitlementsResponse(
    val items: List<EntitlementItem> = emptyList()
)

@Serializable
private data class EntitlementItem(val name: String)

@Serializable
data class MinecraftProfile(
    val id: String,
    val name: String
)

data class AuthenticatedAccount(
    val uuid: String,
    val username: String,
    val minecraftAccessToken: String,
    val refreshToken: String,
    val ownsGame: Boolean
)

class SecureTokenStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "chira_secure_tokens",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveRefreshToken(uuid: String, refreshToken: String) {
        prefs.edit().putString("rt_$uuid", refreshToken).apply()
    }

    fun getRefreshToken(uuid: String): String? = prefs.getString("rt_$uuid", null)

    fun removeToken(uuid: String) {
        prefs.edit().remove("rt_$uuid").apply()
    }
}

class MicrosoftAuthClient(
    private val http: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun requestDeviceCode(clientId: String): DeviceCodePrompt = withContext(Dispatchers.IO) {
        if (clientId.isBlank()) throw AuthFailure.MissingClientId
        val body = FormBody.Builder()
            .add("client_id", clientId.trim())
            .add("scope", "XboxLive.signin offline_access")
            .build()
        val req = Request.Builder()
            .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw AuthFailure.NetworkOrApi("Device-code request failed (HTTP ${resp.code}).")
            }
            json.decodeFromString(DeviceCodePrompt.serializer(), raw)
        }
    }

    suspend fun pollAndAuthenticate(
        clientId: String,
        prompt: DeviceCodePrompt
    ): AuthenticatedAccount = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + prompt.expiresIn * 1000L
        var intervalMs = prompt.interval.coerceAtLeast(3) * 1000L

        while (System.currentTimeMillis() < deadline) {
            delay(intervalMs)
            val body = FormBody.Builder()
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("client_id", clientId.trim())
                .add("device_code", prompt.deviceCode)
                .build()
            val req = Request.Builder()
                .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/token")
                .post(body)
                .build()
            val parsed = http.newCall(req).execute().use { resp ->
                json.decodeFromString(OAuthTokenResponse.serializer(), resp.body?.string().orEmpty())
            }
            when (parsed.error) {
                null -> {
                    val msToken = parsed.accessToken ?: throw AuthFailure.NetworkOrApi("Missing access token.")
                    val refresh = parsed.refreshToken.orEmpty()
                    return@withContext exchangeMicrosoftToken(msToken, refresh)
                }
                "authorization_pending" -> continue
                "slow_down" -> intervalMs += 5000L
                "expired_token" -> throw AuthFailure.NetworkOrApi("Device code expired. Please try again.")
                "authorization_declined" -> throw AuthFailure.NetworkOrApi("Sign-in cancelled by user.")
                else -> throw AuthFailure.NetworkOrApi(parsed.errorDescription ?: parsed.error)
            }
        }
        throw AuthFailure.NetworkOrApi("Timed out waiting for Microsoft device-code sign-in.")
    }

    suspend fun refreshSilently(clientId: String, refreshToken: String): AuthenticatedAccount =
        withContext(Dispatchers.IO) {
            if (clientId.isBlank()) throw AuthFailure.MissingClientId
            val body = FormBody.Builder()
                .add("client_id", clientId.trim())
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("scope", "XboxLive.signin offline_access")
                .build()
            val req = Request.Builder()
                .url("https://login.microsoftonline.com/consumers/oauth2/v2.0/token")
                .post(body)
                .build()
            val parsed = http.newCall(req).execute().use { resp ->
                json.decodeFromString(OAuthTokenResponse.serializer(), resp.body?.string().orEmpty())
            }
            val msToken = parsed.accessToken
                ?: throw AuthFailure.NetworkOrApi("Session expired. Please sign in again.")
            exchangeMicrosoftToken(msToken, parsed.refreshToken ?: refreshToken)
        }

    private fun exchangeMicrosoftToken(msAccessToken: String, refreshToken: String): AuthenticatedAccount {
        // 1. Xbox Live token
        val xblPayload = """{"Properties":{"AuthMethod":"RPS","SiteName":"user.auth.xboxlive.com","RpsTicket":"d=$msAccessToken"},"RelyingParty":"http://auth.xboxlive.com","TokenType":"JWT"}"""
        val xbl = postJson("https://user.auth.xboxlive.com/user/authenticate", xblPayload)
        val xblParsed = json.decodeFromString(XblResponse.serializer(), xbl.second)
        val xblToken = xblParsed.token ?: throw AuthFailure.NetworkOrApi("Xbox Live auth failed.")
        val userHash = xblParsed.displayClaims?.xui?.firstOrNull()?.uhs
            ?: throw AuthFailure.NetworkOrApi("Missing Xbox user hash (uhs).")

        // 2. XSTS token
        val xstsPayload = """{"Properties":{"SandboxId":"RETAIL","UserTokens":["$xblToken"]},"RelyingParty":"rp://api.minecraftservices.com/","TokenType":"JWT"}"""
        val xsts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", xstsPayload)
        val xstsParsed = json.decodeFromString(XblResponse.serializer(), xsts.second)
        if (xsts.first == 401) {
            when (xstsParsed.xErr) {
                2148916233L -> throw AuthFailure.NoXboxAccount
                2148916235L -> throw AuthFailure.RegionRestricted
                2148916236L, 2148916237L, 2148916238L -> throw AuthFailure.ChildAccount
                else -> throw AuthFailure.NetworkOrApi("XSTS authorization rejected (XErr ${xstsParsed.xErr}).")
            }
        }
        val xstsToken = xstsParsed.token ?: throw AuthFailure.NetworkOrApi("Missing XSTS token.")

        // 3. Minecraft Services login
        val mcPayload = """{"identityToken":"XBL3.0 x=$userHash;$xstsToken"}"""
        val mcResp = postJson("https://api.minecraftservices.com/authentication/login_with_xbox", mcPayload)
        if (mcResp.first == 403) throw AuthFailure.UnapprovedAzureApp
        if (mcResp.first !in 200..299) {
            throw AuthFailure.NetworkOrApi("Minecraft Services login failed (HTTP ${mcResp.first}).")
        }
        val mcToken = json.decodeFromString(MinecraftLoginResponse.serializer(), mcResp.second).accessToken

        // 4. Verify ownership via /entitlements/mcstore
        val entReq = Request.Builder()
            .url("https://api.minecraftservices.com/entitlements/mcstore")
            .header("Authorization", "Bearer $mcToken")
            .get()
            .build()
        val ownsGame = http.newCall(entReq).execute().use { resp ->
            if (!resp.isSuccessful) false
            else {
                val parsed = json.decodeFromString(EntitlementsResponse.serializer(), resp.body?.string().orEmpty())
                parsed.items.any { it.name.contains("minecraft", ignoreCase = true) }
            }
        }
        if (!ownsGame) throw AuthFailure.NoMinecraftLicense

        // 5. Fetch Minecraft profile
        val profileReq = Request.Builder()
            .url("https://api.minecraftservices.com/minecraft/profile")
            .header("Authorization", "Bearer $mcToken")
            .get()
            .build()
        val profile = http.newCall(profileReq).execute().use { resp ->
            if (!resp.isSuccessful) throw AuthFailure.NoMinecraftLicense
            json.decodeFromString(MinecraftProfile.serializer(), resp.body?.string().orEmpty())
        }

        return AuthenticatedAccount(
            uuid = formatDashedUuid(profile.id),
            username = profile.name,
            minecraftAccessToken = mcToken,
            refreshToken = refreshToken,
            ownsGame = true
        )
    }

    private fun postJson(url: String, body: String): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonMedia))
            .build()
        return http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun formatDashedUuid(raw: String): String {
        val clean = raw.replace("-", "")
        if (clean.length != 32) return raw
        return "${clean.substring(0, 8)}-${clean.substring(8, 12)}-${clean.substring(12, 16)}-${clean.substring(16, 20)}-${clean.substring(20)}"
    }
}

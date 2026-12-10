package com.chira.launch.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.chira.launch.BuildConfig
import com.chira.launch.ChiraApplication
import com.chira.launch.R
import com.chira.launch.auth.OfflineAuth
import com.chira.launch.auth.TokenRedactor
import com.chira.launch.data.AccountEntity
import com.chira.launch.data.InstanceEntity
import com.chira.launch.data.LauncherSettings
import com.chira.launch.game.GameSurfaceActivity
import com.chira.launch.game.LaunchCommandBuilder
import com.chira.launch.game.LaunchContext
import com.chira.launch.net.ChiraJson
import com.chira.launch.net.ModrinthProjectHit
import com.chira.launch.net.VersionManifestV2
import com.chira.launch.net.VersionMetadata
import com.chira.launch.net.VersionSummary
import com.chira.launch.render.ControlsOverlayView
import com.chira.launch.render.InputBridge
import com.chira.launch.runtime.LaunchReadiness
import com.chira.launch.runtime.RuntimeComponentSpec
import com.chira.launch.runtime.RuntimeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.UUID

private fun shareText(context: Context, subject: String, body: String) {
    val safeBody = TokenRedactor.mask(body)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, safeBody)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(Intent.createChooser(intent, subject))
}

@Composable
fun HomeScreen(
    app: ChiraApplication,
    settings: LauncherSettings,
    onSelectInstance: (String) -> Unit,
    onLog: (String) -> Unit,
    onOpenConsole: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenRuntimes: () -> Unit,
    onOpenAccounts: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val instances by app.database.instanceDao().observeAll().collectAsState(initial = emptyList())
    val accounts by app.database.accountDao().observeAll().collectAsState(initial = emptyList())
    var launchMessage by remember { mutableStateOf<String?>(null) }
    var missingRuntimePrompt by remember { mutableStateOf(false) }
    var preparingPlay by remember { mutableStateOf(false) }

    val selectedInstance = instances.firstOrNull { it.id == settings.selectedInstanceId }
        ?: instances.firstOrNull()
    val activeAccount = accounts.firstOrNull { it.isActive } ?: accounts.firstOrNull()
    val effectiveRenderer = selectedInstance?.rendererOverride ?: settings.renderer
    val effectiveRamMb = selectedInstance?.ramMb ?: settings.defaultRamMb
    val activeVersionId = selectedInstance?.let { inst ->
        if (inst.modLoader != "vanilla" && inst.loaderVersion.isNotBlank()) {
            val loaderPrefix = when (inst.modLoader) {
                "fabric" -> "fabric-loader-${inst.loaderVersion}-${inst.minecraftVersion}"
                "quilt" -> "quilt-loader-${inst.loaderVersion}-${inst.minecraftVersion}"
                else -> inst.minecraftVersion
            }
            if (app.versionInstaller.isVersionInstalled(app.chiraRootDir, loaderPrefix)) loaderPrefix
            else inst.minecraftVersion
        } else {
            inst.minecraftVersion
        }
    } ?: "1.21.4"
    val requiredJava = selectedInstance?.javaVersionOverride
        ?: RuntimeManager.inferRequiredJavaMajor(selectedInstance?.minecraftVersion ?: activeVersionId)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (instances.size > 1) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                instances.forEach { inst ->
                    val isSelected = inst.id == selectedInstance?.id
                    if (isSelected) {
                        Button(onClick = { onSelectInstance(inst.id) }) {
                            Text(inst.name, maxLines = 1, softWrap = false)
                        }
                    } else {
                        OutlinedButton(onClick = { onSelectInstance(inst.id) }) {
                            Text(inst.name, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = selectedInstance?.name ?: "No Minecraft version installed yet",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "${selectedInstance?.minecraftVersion ?: "1.21.4"} · ${selectedInstance?.modLoader ?: "vanilla"} · Java $requiredJava · $effectiveRamMb MB RAM · $effectiveRenderer",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = activeAccount?.let { "Account: ${it.username} (${it.accountType})" }
                        ?: "No account selected — tap Accounts to add Offline or Microsoft login",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        enabled = !preparingPlay,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                preparingPlay = true
                                missingRuntimePrompt = false
                                try {
                                    if (selectedInstance == null) {
                                        launchMessage = "No installed instance found. Open Versions and tap Install on a Minecraft version first."
                                        return@launch
                                    }
                                    if (activeAccount == null) {
                                        launchMessage = "No account selected. Add an Offline or Microsoft account in Accounts before launching."
                                        return@launch
                                    }
                                    if (!app.versionInstaller.isVersionInstalled(app.chiraRootDir, activeVersionId)) {
                                        launchMessage = "Minecraft $activeVersionId files are incomplete. Open Versions and tap Install/Verify."
                                        return@launch
                                    }

                                    // Silently refresh Microsoft token if using an MSA account
                                    var accessToken = "0"
                                    var userType = "legacy"
                                    if (activeAccount.accountType == "microsoft") {
                                        val clientId = settings.azureClientIdOverride.ifBlank { BuildConfig.AZURE_CLIENT_ID }
                                        val refresh = app.tokenStore.getRefreshToken(activeAccount.uuid)
                                        if (refresh.isNullOrBlank()) {
                                            launchMessage = "Microsoft refresh token missing. Sign in again on the Accounts screen."
                                            return@launch
                                        }
                                        val authed = app.microsoftAuth.refreshSilently(clientId, refresh)
                                        app.tokenStore.saveRefreshToken(authed.uuid, authed.refreshToken)
                                        accessToken = authed.minecraftAccessToken
                                        userType = "msa"
                                    }

                                    val jsonFile = File(app.chiraRootDir, "versions/$activeVersionId/$activeVersionId.json")
                                    val versionMeta = withContext(Dispatchers.IO) {
                                        val raw = ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), jsonFile.readText())
                                        val pId = raw.inheritsFrom
                                        if (!pId.isNullOrBlank()) {
                                            val pFile = File(app.chiraRootDir, "versions/$pId/$pId.json")
                                            if (pFile.exists()) {
                                                LaunchCommandBuilder.mergeVersions(
                                                    ChiraJson.instance.decodeFromString(VersionMetadata.serializer(), pFile.readText()),
                                                    raw
                                                )
                                            } else raw
                                        } else raw
                                    }

                                    val cpFiles = withContext(Dispatchers.IO) {
                                        app.versionInstaller.buildClasspath(app.chiraRootDir, activeVersionId)
                                    }
                                    val gameDir = File(app.chiraRootDir, "instances/${selectedInstance.id}").apply { mkdirs() }
                                    val nativesDir = File(app.chiraRootDir, "versions/$activeVersionId/natives").apply { mkdirs() }
                                    val javaSpec = app.runtimeManager.catalog.firstOrNull { it.majorVersion == requiredJava }
                                        ?: app.runtimeManager.catalog.first { it.majorVersion == 21 }
                                    val javaBin = app.runtimeManager.resolveBinaryFile(javaSpec)?.absolutePath
                                        ?: "/data/runtimes/${javaSpec.relativeBinaryPath}"

                                    val cmd = LaunchCommandBuilder.buildCommand(
                                        javaBinary = javaBin,
                                        version = versionMeta,
                                        ctx = LaunchContext(
                                            authPlayerName = activeAccount.username,
                                            versionName = activeVersionId,
                                            gameDirectory = gameDir.absolutePath,
                                            assetsRoot = File(app.chiraRootDir, "assets").absolutePath,
                                            assetsIndexName = versionMeta.assetIndex?.id ?: versionMeta.assets ?: activeVersionId,
                                            authUuid = activeAccount.uuid,
                                            authAccessToken = accessToken,
                                            userType = userType,
                                            versionType = versionMeta.type,
                                            nativesDirectory = nativesDir.absolutePath,
                                            classpath = cpFiles.joinToString(":") { it.absolutePath },
                                            ramMb = effectiveRamMb,
                                            customJvmArgs = selectedInstance.jvmArgs.split(Regex("\\s+")).filter { it.isNotBlank() }
                                        )
                                    )
                                    onLog("[INFO] Preflight passed: ${cpFiles.size} classpath JARs, natives=${nativesDir.list()?.size ?: 0} files.")
                                    onLog("[INFO] Built launch command: ${cmd.joinToString(" ")}")

                                    val nativeLibDir = context.applicationInfo.nativeLibraryDir
                                    when (val readiness = app.runtimeManager.checkReadiness(requiredJava, effectiveRenderer, nativeLibDir, context)) {
                                        is LaunchReadiness.MissingComponents -> {
                                            missingRuntimePrompt = true
                                            launchMessage = readiness.guidance
                                            onLog("[WARN] Launch blocked: ${readiness.guidance}")
                                        }
                                        LaunchReadiness.Ready -> {
                                            val prepared = app.runtimeManager.ensureReadyForLaunch(
                                                context = context,
                                                requiredJavaMajor = requiredJava,
                                                preferredRendererId = effectiveRenderer,
                                                onStatus = { status ->
                                                    launchMessage = status
                                                    onLog("[INFO] $status")
                                                }
                                            )
                                            if (!app.runtimeManager.hasNativeJniBridgeInApk(nativeLibDir)) {
                                                missingRuntimePrompt = true
                                                launchMessage = "All game files (${cpFiles.size} JARs) and OpenJDK ${requiredJava} are ready, " +
                                                    "but libpojavexec.so is missing from nativeLibraryDir. Rebuild via GitHub Actions to auto-bundle PojavLauncher libraries."
                                                onLog("[WARN] Missing libpojavexec.so in nativeLibraryDir ($nativeLibDir).")
                                            } else {
                                                val splitCmd = LaunchCommandBuilder.buildSplitCommand(
                                                    version = versionMeta,
                                                    ctx = LaunchContext(
                                                        authPlayerName = activeAccount.username,
                                                        versionName = activeVersionId,
                                                        gameDirectory = gameDir.absolutePath,
                                                        assetsRoot = File(app.chiraRootDir, "assets").absolutePath,
                                                        assetsIndexName = versionMeta.assetIndex?.id ?: versionMeta.assets ?: activeVersionId,
                                                        authUuid = activeAccount.uuid,
                                                        authAccessToken = accessToken,
                                                        userType = userType,
                                                        versionType = versionMeta.type,
                                                        nativesDirectory = nativesDir.absolutePath,
                                                        classpath = cpFiles.joinToString(":") { it.absolutePath },
                                                        ramMb = effectiveRamMb,
                                                        customJvmArgs = selectedInstance.jvmArgs.split(Regex("\\s+")).filter { it.isNotBlank() }
                                                    )
                                                )
                                                val profileFile = File(app.chiraRootDir, "controls/${selectedInstance.controlProfileId}.json")
                                                val profileJson = if (profileFile.exists()) profileFile.readText() else null

                                                app.database.instanceDao().upsert(
                                                    selectedInstance.copy(lastPlayedEpochMs = System.currentTimeMillis())
                                                )

                                                launchMessage = null
                                                onLog("[INFO] Launching Minecraft $activeVersionId (Java $requiredJava, renderer=${prepared.rendererId}, ${cpFiles.size} JARs)...")
                                                context.startActivity(
                                                    GameSurfaceActivity.createIntent(
                                                        context = context,
                                                        mcVersion = activeVersionId,
                                                        javaHome = prepared.javaHome.absolutePath,
                                                        javaMajor = requiredJava,
                                                        rendererId = prepared.rendererId,
                                                        rendererLib = prepared.rendererLibName,
                                                        extraRendererDir = prepared.extraRendererDir,
                                                        gameDir = gameDir.absolutePath,
                                                        nativesDir = nativesDir.absolutePath,
                                                        classpath = cpFiles.joinToString(":") { it.absolutePath },
                                                        mainClass = splitCmd.mainClass,
                                                        ramMb = effectiveRamMb,
                                                        jvmArgs = ArrayList(splitCmd.jvmArgs),
                                                        gameArgs = ArrayList(splitCmd.gameArgs),
                                                        controlProfileJson = profileJson
                                                    )
                                                )
                                            }
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (ex: Exception) {
                                    launchMessage = "Launch check failed: ${ex.message}"
                                    onLog("[ERROR] Launch preflight failed: ${ex.message}")
                                } finally {
                                    preparingPlay = false
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (preparingPlay) "Checking..." else stringResource(R.string.action_play),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    OutlinedButton(onClick = onOpenRuntimes) {
                        Text(
                            text = stringResource(R.string.nav_runtimes),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(onClick = onOpenConsole, modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nav_console),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    OutlinedButton(onClick = onOpenUpdates, modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nav_updates),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        launchMessage?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = msg, style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (missingRuntimePrompt) {
                            Button(onClick = onOpenRuntimes) {
                                Text("Manage Runtimes", maxLines = 1, softWrap = false)
                            }
                        } else if (activeAccount == null) {
                            Button(onClick = onOpenAccounts) {
                                Text("Open Accounts", maxLines = 1, softWrap = false)
                            }
                        }
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(TokenRedactor.mask(msg))) }) {
                            Text(stringResource(R.string.action_copy), maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = { shareText(context, "ChiraLaunch Diagnostic", msg) }) {
                            Text(stringResource(R.string.action_share), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.legal_disclaimer),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun InstancesScreen(
    app: ChiraApplication,
    selectedInstanceId: String,
    downloadThreads: Int,
    onSelectForHome: (String) -> Unit,
    onLog: (String) -> Unit
) {
    val instances by app.database.instanceDao().observeAll().collectAsState(initial = emptyList())
    val installState by app.versionInstaller.state.collectAsState()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("1.21.4") }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Instance name") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = version,
                onValueChange = { version = it },
                label = { Text("MC version") },
                modifier = Modifier.weight(0.6f),
                singleLine = true
            )
        }
        Button(
            onClick = {
                if (name.isNotBlank()) {
                    val cleanVer = version.trim().ifBlank { "1.21.4" }
                    val id = UUID.randomUUID().toString()
                    val entity = InstanceEntity(
                        id = id,
                        name = name.trim(),
                        minecraftVersion = cleanVer,
                        javaVersionOverride = RuntimeManager.inferRequiredJavaMajor(cleanVer)
                    )
                    scope.launch {
                        app.database.instanceDao().upsert(entity)
                        File(app.chiraRootDir, "instances/$id/mods").mkdirs()
                        File(app.chiraRootDir, "instances/$id/resourcepacks").mkdirs()
                        File(app.chiraRootDir, "instances/$id/shaderpacks").mkdirs()
                        File(app.chiraRootDir, "instances/$id/saves").mkdirs()
                    }
                    name = ""
                }
            }
        ) { Text("Create instance") }

        if (installState.versionId.isNotBlank()) {
            Text(
                text = installState.statusText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(instances, key = { it.id }) { inst ->
                val isSelected = inst.id == selectedInstanceId
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isSelected) "${inst.name} (Selected)" else inst.name,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "${inst.minecraftVersion} · ${inst.modLoader}${if (inst.loaderVersion.isNotBlank()) " ${inst.loaderVersion}" else ""} · ${inst.ramMb} MB",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { onSelectForHome(inst.id) }) {
                                    Text("Play Tab", maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(onClick = { scope.launch { app.database.instanceDao().delete(inst) } }) {
                                    Text("Delete", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = !installState.active,
                                onClick = {
                                    app.versionInstaller.startInstallModLoader(
                                        appScope = app.appScope,
                                        mcVersion = inst.minecraftVersion,
                                        loaderType = "fabric",
                                        chiraRootDir = app.chiraRootDir,
                                        concurrency = downloadThreads,
                                        onLog = onLog,
                                        onInstalled = { _, loaderVer ->
                                            app.database.instanceDao().upsert(
                                                inst.copy(modLoader = "fabric", loaderVersion = loaderVer)
                                            )
                                        }
                                    )
                                }
                            ) { Text("Install Fabric", maxLines = 1, softWrap = false) }
                            OutlinedButton(
                                enabled = !installState.active,
                                onClick = {
                                    app.versionInstaller.startInstallModLoader(
                                        appScope = app.appScope,
                                        mcVersion = inst.minecraftVersion,
                                        loaderType = "quilt",
                                        chiraRootDir = app.chiraRootDir,
                                        concurrency = downloadThreads,
                                        onLog = onLog,
                                        onInstalled = { _, loaderVer ->
                                            app.database.instanceDao().upsert(
                                                inst.copy(modLoader = "quilt", loaderVersion = loaderVer)
                                            )
                                        }
                                    )
                                }
                            ) { Text("Install Quilt", maxLines = 1, softWrap = false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VersionsScreen(app: ChiraApplication, downloadThreads: Int, onLog: (String) -> Unit) {
    val installState by app.versionInstaller.state.collectAsState()
    var versions by remember { mutableStateOf<List<VersionSummary>>(emptyList()) }
    var latestReleaseId by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("release") }
    var search by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var installedVersionIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun refreshInstalledFlags(list: List<VersionSummary>) {
        installedVersionIds = list
            .asSequence()
            .take(200)
            .filter { app.versionInstaller.isVersionInstalled(app.chiraRootDir, it.id) }
            .map { it.id }
            .toSet()
    }

    LaunchedEffect(installState.active) {
        if (!installState.active && versions.isNotEmpty()) {
            refreshInstalledFlags(versions)
        }
    }

    LaunchedEffect(Unit) {
        try {
            val manifest = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("https://launchermeta.mojang.com/mc/game/version_manifest_v2.json")
                    .build()
                app.httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    ChiraJson.instance.decodeFromString(
                        VersionManifestV2.serializer(),
                        resp.body?.string().orEmpty()
                    )
                }
            }
            versions = manifest.versions
            latestReleaseId = manifest.latest.release
            refreshInstalledFlags(manifest.versions)
            onLog("[INFO] Loaded ${manifest.versions.size} versions from Mojang manifest v2.")
        } catch (ex: Exception) {
            error = "Could not load Mojang manifest: ${ex.message}"
        }
    }

    val filtered = versions.filter { v ->
        (filter == "all" || v.type == filter) &&
            (search.isBlank() || v.id.contains(search, ignoreCase = true))
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search version (e.g. 1.21.4)") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            latestReleaseId?.let { latest ->
                OutlinedButton(onClick = { filter = "release"; search = latest }) {
                    Text("Latest", maxLines = 1, softWrap = false)
                }
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("release" to "Releases", "snapshot" to "Snapshots", "old_beta" to "Beta", "old_alpha" to "Alpha").forEach { (key, label) ->
                if (filter == key) {
                    Button(onClick = { filter = key }) { Text(label, maxLines = 1, softWrap = false) }
                } else {
                    OutlinedButton(onClick = { filter = key }) { Text(label, maxLines = 1, softWrap = false) }
                }
            }
        }
        if (installState.versionId.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (installState.active) "Installing ${installState.versionId}..." else installState.statusText,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (installState.active) {
                            OutlinedButton(onClick = { app.versionInstaller.cancelInstall() }) {
                                Text(stringResource(R.string.action_cancel), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    if (installState.active) {
                        Text(
                            text = installState.statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (installState.totalFiles > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (installState.completedFiles.toFloat() / installState.totalFiles.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered.take(120), key = { it.id }) { item ->
                val isInstallingThis = installState.active && installState.versionId == item.id
                val isInstalled = item.id in installedVersionIds
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.id, fontFamily = FontFamily.Monospace)
                            Text(
                                "${item.type} · ${item.releaseTime.take(10)}${if (isInstalled) " · Installed" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isInstalled && !isInstallingThis) {
                            OutlinedButton(
                                enabled = !installState.active,
                                onClick = {
                                    app.versionInstaller.startInstall(
                                        appScope = app.appScope,
                                        summary = item,
                                        chiraRootDir = app.chiraRootDir,
                                        concurrency = downloadThreads,
                                        onLog = onLog
                                    )
                                }
                            ) {
                                Text("Verify", maxLines = 1, softWrap = false)
                            }
                        } else {
                            Button(
                                enabled = !installState.active,
                                onClick = {
                                    app.versionInstaller.startInstall(
                                        appScope = app.appScope,
                                        summary = item,
                                        chiraRootDir = app.chiraRootDir,
                                        concurrency = downloadThreads,
                                        onLog = onLog,
                                        onInstalled = { meta ->
                                            val instId = "mc-${item.id}"
                                            File(app.chiraRootDir, "instances/$instId/mods").mkdirs()
                                            app.database.instanceDao().upsert(
                                                InstanceEntity(
                                                    id = instId,
                                                    name = "Minecraft ${item.id}",
                                                    minecraftVersion = item.id,
                                                    javaVersionOverride = meta.javaVersion?.majorVersion
                                                        ?: RuntimeManager.inferRequiredJavaMajor(item.id)
                                                )
                                            )
                                            app.settingsRepository.setSelectedInstanceId(instId)
                                        }
                                    )
                                }
                            ) {
                                Text(
                                    text = if (isInstallingThis) {
                                        if (installState.totalFiles > 0) "${installState.completedFiles}/${installState.totalFiles}" else "..."
                                    } else {
                                        stringResource(R.string.action_install)
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ModsScreen(app: ChiraApplication, onLog: (String) -> Unit) {
    val instances by app.database.instanceDao().observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("sodium") }
    var hits by remember { mutableStateOf<List<ModrinthProjectHit>>(emptyList()) }
    var status by remember { mutableStateOf("Search Modrinth API v2 and tap Install") }
    var installingModId by remember { mutableStateOf<String?>(null) }
    var selectedTargetId by remember { mutableStateOf("") }
    val targetInstance = instances.firstOrNull { it.id == selectedTargetId } ?: instances.firstOrNull()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (instances.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                instances.forEach { inst ->
                    val active = inst.id == targetInstance?.id
                    if (active) {
                        Button(onClick = { selectedTargetId = inst.id }) {
                            Text("${inst.name} (${inst.minecraftVersion})", maxLines = 1, softWrap = false)
                        }
                    } else {
                        OutlinedButton(onClick = { selectedTargetId = inst.id }) {
                            Text(inst.name, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search mods") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Button(onClick = {
                scope.launch {
                    status = "Searching Modrinth..."
                    try {
                        val resp = app.modrinthClient.searchMods(
                            query = query,
                            gameVersion = targetInstance?.minecraftVersion,
                            loader = targetInstance?.modLoader
                        )
                        hits = resp.hits
                        status = "${resp.totalHits} matching mods"
                    } catch (ex: Exception) {
                        status = "Error: ${ex.message}"
                    }
                }
            }) { Text("Search", maxLines = 1, softWrap = false) }
        }
        Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(hits, key = { it.projectId }) { mod ->
                Card(modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(mod.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                mod.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("by ${mod.author} · ${mod.downloads} downloads", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            enabled = installingModId == null,
                            onClick = {
                                val inst = targetInstance
                                if (inst == null) {
                                    status = "Create or install a Minecraft instance first so mods have a target folder."
                                    return@Button
                                }
                                installingModId = mod.projectId
                                status = "Downloading ${mod.title}..."
                                app.appScope.launch {
                                    try {
                                        val modsDir = File(app.chiraRootDir, "instances/${inst.id}/mods")
                                        val saved = app.modrinthClient.installLatestCompatibleMod(
                                            projectId = mod.projectId,
                                            gameVersion = inst.minecraftVersion,
                                            loader = inst.modLoader,
                                            modsDir = modsDir
                                        )
                                        withContext(Dispatchers.Main) {
                                            status = "Installed ${saved.name} to ${inst.name}/mods/"
                                        }
                                        onLog("[INFO] Installed mod ${saved.name} (SHA-512 verified) into ${modsDir.absolutePath}")
                                    } catch (ce: CancellationException) {
                                        throw ce
                                    } catch (ex: Exception) {
                                        withContext(Dispatchers.Main) {
                                            status = "Mod install failed: ${ex.message}"
                                        }
                                        onLog("[ERROR] Mod install failed for ${mod.title}: ${ex.message}")
                                    } finally {
                                        withContext(Dispatchers.Main) {
                                            installingModId = null
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = if (installingModId == mod.projectId) "..." else stringResource(R.string.action_install),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ControlsPreviewScreen(onLog: (String) -> Unit) {
    var lastEvent by remember { mutableStateOf("Tap any control below to test GLFW InputBridge") }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(lastEvent, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
        Card(
            modifier = Modifier.fillMaxWidth().weight(1f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    ControlsOverlayView(ctx).apply {
                        attachBridge(object : InputBridge {
                            override fun sendKey(glfwKey: Int, action: Int, mods: Int) {
                                val msg = "sendKey(key=$glfwKey, action=$action, mods=$mods)"
                                post { lastEvent = msg; onLog("[INPUT] $msg") }
                            }
                            override fun sendMouseButton(button: Int, action: Int) {
                                val msg = "sendMouseButton(btn=$button, action=$action)"
                                post { lastEvent = msg; onLog("[INPUT] $msg") }
                            }
                            override fun sendCursorPos(x: Double, y: Double) = Unit
                            override fun sendScroll(dx: Double, dy: Double) = Unit
                            override fun sendChar(codepoint: Int) = Unit
                        })
                    }
                }
            )
        }
    }
}

@Composable
fun AccountsScreen(
    app: ChiraApplication,
    azureClientIdOverride: String,
    onLog: (String) -> Unit
) {
    val accounts by app.database.accountDao().observeAll().collectAsState(initial = emptyList())
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var offlineName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var deviceUserCode by remember { mutableStateOf<String?>(null) }
    var msaPollJob by remember { mutableStateOf<Job?>(null) }
    val effectiveClientId = azureClientIdOverride.ifBlank { BuildConfig.AZURE_CLIENT_ID }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.offline_disclaimer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = offlineName,
                onValueChange = { offlineName = it },
                label = { Text("Offline username") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Button(onClick = {
                if (OfflineAuth.isValidUsername(offlineName)) {
                    val uuid = OfflineAuth.offlineUuid(offlineName)
                    scope.launch {
                        app.database.accountDao().clearActive()
                        app.database.accountDao().upsert(
                            AccountEntity(uuid = uuid, username = offlineName.trim(), accountType = "offline", isActive = true)
                        )
                    }
                    onLog("[INFO] Added offline account ${offlineName.trim()} ($uuid)")
                    status = "Added ${offlineName.trim()} · UUID $uuid"
                    offlineName = ""
                } else {
                    status = "Use 3-16 letters, numbers, or underscores."
                }
            }) { Text("Add offline", maxLines = 1, softWrap = false) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = msaPollJob == null,
                onClick = {
                    if (effectiveClientId.isBlank()) {
                        status = "Set an Azure Client ID in Settings (or AZURE_CLIENT_ID secret) before Microsoft sign-in."
                    } else {
                        msaPollJob = app.appScope.launch {
                            try {
                                withContext(Dispatchers.Main) {
                                    status = "Requesting Microsoft device code..."
                                }
                                val prompt = app.microsoftAuth.requestDeviceCode(effectiveClientId)
                                withContext(Dispatchers.Main) {
                                    deviceUserCode = prompt.userCode
                                    status = "Open ${prompt.verificationUri} and enter code ${prompt.userCode}. Waiting for login..."
                                }
                                onLog("[INFO] Microsoft device-code flow started (${prompt.verificationUri}).")
                                val authed = app.microsoftAuth.pollAndAuthenticate(effectiveClientId, prompt)
                                app.tokenStore.saveRefreshToken(authed.uuid, authed.refreshToken)
                                app.database.accountDao().clearActive()
                                app.database.accountDao().upsert(
                                    AccountEntity(
                                        uuid = authed.uuid,
                                        username = authed.username,
                                        accountType = "microsoft",
                                        hasGameOwnership = authed.ownsGame,
                                        isActive = true
                                    )
                                )
                                withContext(Dispatchers.Main) {
                                    deviceUserCode = null
                                    status = "Signed in as ${authed.username} (Minecraft ownership verified)."
                                }
                                onLog("[INFO] Signed in Microsoft account ${authed.username} (${authed.uuid}).")
                            } catch (ce: CancellationException) {
                                withContext(Dispatchers.Main) {
                                    deviceUserCode = null
                                    status = "Microsoft sign-in cancelled."
                                }
                                throw ce
                            } catch (ex: Exception) {
                                withContext(Dispatchers.Main) {
                                    deviceUserCode = null
                                    status = ex.message
                                }
                                onLog("[ERROR] Microsoft login failed: ${ex.message}")
                            } finally {
                                withContext(Dispatchers.Main) {
                                    msaPollJob = null
                                }
                            }
                        }
                    }
                }
            ) { Text(if (msaPollJob != null) "Waiting for login..." else "Sign in with Microsoft", maxLines = 1, softWrap = false) }

            deviceUserCode?.let { code ->
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                    Text("Copy $code", maxLines = 1, softWrap = false)
                }
            }
            if (msaPollJob != null) {
                OutlinedButton(onClick = { msaPollJob?.cancel(); msaPollJob = null }) {
                    Text(stringResource(R.string.action_cancel), maxLines = 1, softWrap = false)
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(accounts, key = { it.uuid }) { acc ->
                Card(modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${acc.username}${if (acc.isActive) " (Active)" else ""}", style = MaterialTheme.typography.titleMedium)
                            Text("${acc.accountType} · ${acc.uuid}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    app.database.accountDao().clearActive()
                                    app.database.accountDao().markActive(acc.uuid)
                                }
                            }) { Text("Use", maxLines = 1, softWrap = false) }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    app.tokenStore.removeToken(acc.uuid)
                                    app.database.accountDao().deleteByUuid(acc.uuid)
                                }
                            }) { Text("Remove", maxLines = 1, softWrap = false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RuntimesScreen(
    app: ChiraApplication,
    renderer: String,
    onLog: (String) -> Unit
) {
    val context = LocalContext.current
    val uiState by app.runtimeManager.installState.collectAsState()
    var refreshTick by remember { mutableStateOf(0) }
    var pendingImportSpec by remember { mutableStateOf<RuntimeComponentSpec?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val spec = pendingImportSpec
        pendingImportSpec = null
        if (uri != null && spec != null) {
            app.runtimeManager.startImportLocalPackage(app.appScope, context, uri, spec, onLog)
        }
    }

    LaunchedEffect(uiState.active) {
        if (!uiState.active) refreshTick++
    }

    val nativeLibDir = context.applicationInfo.nativeLibraryDir
    val jniBridgePresent = remember(refreshTick) {
        app.runtimeManager.hasNativeJniBridgeInApk(nativeLibDir)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Runtime & Renderer Packages (arm64-v8a)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Active renderer: $renderer · JNI Surface Bridge in APK: ${if (jniBridgePresent) "Present" else "Not embedded (required for 3D launch on Android 10+)"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (uiState.statusText.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(uiState.statusText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (uiState.active) {
                            OutlinedButton(onClick = { app.runtimeManager.cancelActiveTask() }) {
                                Text(stringResource(R.string.action_cancel), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    if (uiState.active) {
                        LinearProgressIndicator(
                            progress = { (uiState.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(app.runtimeManager.catalog, key = { "${it.id}-$refreshTick" }) { spec ->
                val extractedFile = app.runtimeManager.resolveBinaryFile(spec, nativeLibDir)
                val bundledInApk = app.runtimeManager.isBundledInApk(context, spec, nativeLibDir)
                val isReady = extractedFile != null || bundledInApk
                val statusLabel = when {
                    bundledInApk && extractedFile != null -> "Bundled & Ready"
                    bundledInApk -> "Bundled in APK (auto-extracts on Play)"
                    extractedFile != null -> "Installed"
                    else -> "Missing"
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(spec.label, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$statusLabel · ${spec.license} · ${spec.relativeBinaryPath}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (spec.downloadUrl != null) {
                                Button(
                                    enabled = !uiState.active,
                                    onClick = {
                                        app.runtimeManager.startDownloadComponent(app.appScope, spec, onLog)
                                    }
                                ) {
                                    Text(if (extractedFile != null) "Reinstall" else "Download", maxLines = 1, softWrap = false)
                                }
                            }
                            OutlinedButton(
                                enabled = !uiState.active,
                                onClick = {
                                    pendingImportSpec = spec
                                    filePicker.launch(arrayOf("*/*"))
                                }
                            ) {
                                Text("Import File", maxLines = 1, softWrap = false)
                            }
                            if (extractedFile != null && !spec.relativeBinaryPath.endsWith(".so")) {
                                OutlinedButton(
                                    enabled = !uiState.active,
                                    onClick = {
                                        app.runtimeManager.deleteComponent(spec)
                                        refreshTick++
                                    }
                                ) {
                                    Text("Delete", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(app: ChiraApplication) {
    val installState by app.versionInstaller.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (installState.versionId.isNotBlank()) {
            val dlMb = installState.downloadedBytes / (1024f * 1024f)
            val totalMb = installState.totalBytes / (1024f * 1024f)
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Minecraft ${installState.versionId}", style = MaterialTheme.typography.titleMedium)
                        if (installState.active) {
                            OutlinedButton(onClick = { app.versionInstaller.cancelInstall() }) {
                                Text(stringResource(R.string.action_cancel), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Text(
                        installState.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (installState.totalBytes > 0L) {
                        Text(
                            text = String.format(Locale.US, "%.1f MB / %.1f MB · %d / %d files", dlMb, totalMb, installState.completedFiles, installState.totalFiles),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (installState.active) {
                        if (installState.totalFiles > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (installState.completedFiles.toFloat() / installState.totalFiles.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        } else {
            Text("Download queue is empty", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap Install on any Minecraft version in Versions to start a SHA-1 verified parallel download.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ConsoleScreen(logs: List<String>, onClear: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val allText = remember(logs) { logs.joinToString("\n") { TokenRedactor.mask(it) } }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${logs.size} lines · Masked", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(allText)) }) {
                    Text(stringResource(R.string.action_copy), maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = { shareText(context, "ChiraLaunch Console Logs", allText) }) {
                    Text(stringResource(R.string.action_share), maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = onClear) {
                    Text("Clear", maxLines = 1, softWrap = false)
                }
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(logs) { line ->
                Text(
                    text = TokenRedactor.mask(line),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
fun UpdatesScreen(
    app: ChiraApplication,
    repoSlug: String,
    branch: String,
    onRepoChange: (String) -> Unit,
    onBranchChange: (String) -> Unit,
    onLog: (String) -> Unit
) {
    val context = LocalContext.current
    val updateUi by app.gitHubUpdater.uiState.collectAsState()
    val checking = updateUi.checking
    val downloadingApk = updateUi.downloadingApk
    val downloadProgress = updateUi.downloadProgress
    val statusMessage = updateUi.statusMessage
    val needsPermissionPrompt = updateUi.needsPermissionPrompt
    val updateResult = updateUi.updateResult

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GitHub Public Repo Auto-Update", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Installed build: ${BuildConfig.VERSION_NAME} · Commit ${BuildConfig.GIT_COMMIT_SHA.take(7)}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoSlug,
                        onValueChange = onRepoChange,
                        label = { Text("GitHub Repo (owner/repo)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = branch,
                        onValueChange = onBranchChange,
                        label = { Text("Branch") },
                        modifier = Modifier.weight(0.45f),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        enabled = !checking && !downloadingApk,
                        onClick = {
                            app.gitHubUpdater.startCheckForUpdates(
                                appScope = app.appScope,
                                repoSlug = repoSlug,
                                branch = branch,
                                installedSha = BuildConfig.GIT_COMMIT_SHA,
                                controlsDir = File(app.chiraRootDir, "controls"),
                                onLog = onLog
                            )
                        }
                    ) {
                        Text(if (checking) "Checking..." else "Check for Updates", maxLines = 1, softWrap = false)
                    }

                    val apkUrl = updateResult?.apkUrl
                    if (apkUrl != null) {
                        OutlinedButton(
                            enabled = !downloadingApk && !checking,
                            onClick = {
                                app.gitHubUpdater.startApkDownload(
                                    appScope = app.appScope,
                                    context = context,
                                    apkUrl = apkUrl,
                                    expectedSha256 = updateResult.apkSha256,
                                    onLog = onLog
                                )
                            }
                        ) {
                            Text(if (downloadingApk) "Downloading $downloadProgress%" else "Install ChiraLaunch.apk", maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (downloadingApk) {
                    LinearProgressIndicator(
                        progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (needsPermissionPrompt) {
                    OutlinedButton(onClick = { app.gitHubUpdater.openInstallPermissionSettings(context) }) {
                        Text("Allow App Installs in Android Settings", maxLines = 1, softWrap = false)
                    }
                }

                statusMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        updateResult?.let { res ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${res.latestSha.take(7)} · ${res.commitMessage}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${res.commitsAhead} commit(s) · ${res.changedFiles.size} changed file(s) · ${res.syncedAssetCount} control JSON(s) hot-synced",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(res.changedFiles, key = { it.filename }) { file ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.filename, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = "${file.status.uppercase()} (+${file.additions} / -${file.deletions})${if (file.syncedLocally) " · Hot-synced" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    darkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    defaultRamMb: Int,
    onRamChange: (Int) -> Unit,
    downloadThreads: Int,
    onThreadsChange: (Int) -> Unit,
    renderer: String,
    onRendererChange: (String) -> Unit,
    azureClientIdOverride: String,
    onAzureClientIdChange: (String) -> Unit,
    onOpenRuntimes: () -> Unit,
    onOpenUpdates: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Dark theme", style = MaterialTheme.typography.titleMedium)
            Switch(checked = darkTheme, onCheckedChange = onToggleTheme)
        }
        Column {
            Text("Default RAM: $defaultRamMb MB", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = defaultRamMb.toFloat(),
                onValueChange = { onRamChange((it.toInt() / 256) * 256) },
                valueRange = 512f..8192f
            )
        }
        Column {
            Text("Parallel download threads: $downloadThreads", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = downloadThreads.toFloat(),
                onValueChange = { onThreadsChange(it.toInt()) },
                valueRange = 4f..16f
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("OpenGL translation renderer", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("gl4es", "ltw", "mobileglues").forEach { id ->
                    if (renderer == id) Button(onClick = { onRendererChange(id) }) { Text(id, maxLines = 1, softWrap = false) }
                    else OutlinedButton(onClick = { onRendererChange(id) }) { Text(id, maxLines = 1, softWrap = false) }
                }
            }
        }
        OutlinedTextField(
            value = azureClientIdOverride,
            onValueChange = onAzureClientIdChange,
            label = { Text("Azure Client ID Override (optional)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Java Runtimes & Renderers", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Download OpenJDK 8/17, MobileGlues, or import local packages",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = onOpenRuntimes) {
                    Text("Open", maxLines = 1, softWrap = false)
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("GitHub Auto-Update", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Commit ${BuildConfig.GIT_COMMIT_SHA.take(7)} · ${BuildConfig.GITHUB_REPO}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = onOpenUpdates) {
                    Text("Check", maxLines = 1, softWrap = false)
                }
            }
        }
        Text(stringResource(R.string.legal_disclaimer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

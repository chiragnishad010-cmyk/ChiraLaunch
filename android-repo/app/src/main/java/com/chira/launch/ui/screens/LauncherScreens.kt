package com.chira.launch.ui.screens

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.chira.launch.BuildConfig
import com.chira.launch.ChiraApplication
import com.chira.launch.R
import com.chira.launch.auth.OfflineAuth
import com.chira.launch.auth.TokenRedactor
import com.chira.launch.data.AccountEntity
import com.chira.launch.data.InstanceEntity
import com.chira.launch.net.ChiraJson
import com.chira.launch.net.ModrinthProjectHit
import com.chira.launch.net.VersionManifestV2
import com.chira.launch.net.VersionSummary
import com.chira.launch.render.ControlsOverlayView
import com.chira.launch.render.InputBridge
import com.chira.launch.runtime.LaunchReadiness
import com.chira.launch.update.ApkInstallOutcome
import com.chira.launch.update.RepoUpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.UUID

@Composable
fun HomeScreen(
    app: ChiraApplication,
    renderer: String,
    ramMb: Int,
    onLog: (String) -> Unit,
    onOpenConsole: () -> Unit,
    onOpenUpdates: () -> Unit
) {
    val instances by app.database.instanceDao().observeAll().collectAsState(initial = emptyList())
    val accounts by app.database.accountDao().observeAll().collectAsState(initial = emptyList())
    var launchMessage by remember { mutableStateOf<String?>(null) }
    val selectedInstance = instances.firstOrNull()
    val activeAccount = accounts.firstOrNull { it.isActive } ?: accounts.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = selectedInstance?.name ?: "Default Survival 1.21.4",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "${selectedInstance?.minecraftVersion ?: "1.21.4"} · ${selectedInstance?.modLoader ?: "vanilla"} · ${selectedInstance?.ramMb ?: ramMb} MB RAM · $renderer",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = activeAccount?.let { "Account: ${it.username} (${it.accountType})" }
                        ?: "No account selected — add an account in Accounts",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            when (val status = app.runtimeManager.checkReadiness(21, renderer)) {
                                LaunchReadiness.Ready -> {
                                    launchMessage = "Runtime verified. Handing off to JVM bootstrap."
                                    onLog("[INFO] All native runtime components verified for launch.")
                                }
                                is LaunchReadiness.MissingComponents -> {
                                    launchMessage = status.guidance
                                    onLog("[WARN] Launch blocked: ${status.guidance}")
                                }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.action_play))
                    }
                    OutlinedButton(onClick = onOpenConsole) {
                        Text(stringResource(R.string.nav_console))
                    }
                    OutlinedButton(onClick = onOpenUpdates) {
                        Text(stringResource(R.string.nav_updates))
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
                Text(
                    text = msg,
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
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
fun InstancesScreen(app: ChiraApplication) {
    val instances by app.database.instanceDao().observeAll().collectAsState(initial = emptyList())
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
                    val entity = InstanceEntity(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        minecraftVersion = version.trim().ifBlank { "1.21.4" }
                    )
                    scope.launch { app.database.instanceDao().upsert(entity) }
                    name = ""
                }
            }
        ) { Text("Create instance") }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(instances, key = { it.id }) { inst ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(inst.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${inst.minecraftVersion} · ${inst.modLoader} · ${inst.ramMb} MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { scope.launch { app.database.instanceDao().delete(inst) } }) {
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VersionsScreen(app: ChiraApplication, downloadThreads: Int, onLog: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val installState by app.versionInstaller.state.collectAsState()
    var versions by remember { mutableStateOf<List<VersionSummary>>(emptyList()) }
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
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search version (e.g. 1.21.4)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("release" to "Releases", "snapshot" to "Snapshots", "old_beta" to "Beta", "old_alpha" to "Alpha").forEach { (key, label) ->
                if (filter == key) {
                    Button(onClick = { filter = key }) { Text(label) }
                } else {
                    OutlinedButton(onClick = { filter = key }) { Text(label) }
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
                    Text(
                        text = if (installState.active) "Installing ${installState.versionId}..." else installState.statusText,
                        style = MaterialTheme.typography.titleMedium
                    )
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
                                    scope.launch {
                                        app.versionInstaller.installVersion(item, app.chiraRootDir, downloadThreads, onLog)
                                        refreshInstalledFlags(versions)
                                    }
                                }
                            ) {
                                Text("Verify")
                            }
                        } else {
                            Button(
                                enabled = !installState.active,
                                onClick = {
                                    scope.launch {
                                        val res = app.versionInstaller.installVersion(item, app.chiraRootDir, downloadThreads, onLog)
                                        if (res.isSuccess) {
                                            val meta = res.getOrNull()
                                            app.database.instanceDao().upsert(
                                                InstanceEntity(
                                                    id = "mc-${item.id}",
                                                    name = "Minecraft ${item.id}",
                                                    minecraftVersion = item.id,
                                                    javaVersionOverride = meta?.javaVersion?.majorVersion
                                                )
                                            )
                                            refreshInstalledFlags(versions)
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    if (isInstallingThis) {
                                        if (installState.totalFiles > 0) "${installState.completedFiles}/${installState.totalFiles}" else "..."
                                    } else {
                                        stringResource(R.string.action_install)
                                    }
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
fun ModsScreen(app: ChiraApplication) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("sodium") }
    var hits by remember { mutableStateOf<List<ModrinthProjectHit>>(emptyList()) }
    var status by remember { mutableStateOf("Search Modrinth API v2") }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    status = "Searching..."
                    try {
                        val resp = app.modrinthClient.searchMods(query = query)
                        hits = resp.hits
                        status = "${resp.totalHits} matching mods"
                    } catch (ex: Exception) {
                        status = "Error: ${ex.message}"
                    }
                }
            }) { Text("Search") }
        }
        Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(hits, key = { it.projectId }) { mod ->
                Card(modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(mod.title, style = MaterialTheme.typography.titleMedium)
                        Text(mod.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("by ${mod.author} · ${mod.downloads} downloads", style = MaterialTheme.typography.labelMedium)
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
fun AccountsScreen(app: ChiraApplication, onLog: (String) -> Unit) {
    val accounts by app.database.accountDao().observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var offlineName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }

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
            }) { Text("Add offline") }
        }
        OutlinedButton(onClick = {
            if (BuildConfig.AZURE_CLIENT_ID.isBlank()) {
                status = "Set AZURE_CLIENT_ID in GitHub repository secrets before using Microsoft device-code login."
            } else {
                scope.launch {
                    try {
                        val prompt = app.microsoftAuth.requestDeviceCode(BuildConfig.AZURE_CLIENT_ID)
                        status = "Visit ${prompt.verificationUri} and enter code: ${prompt.userCode}"
                    } catch (ex: Exception) {
                        status = ex.message
                    }
                }
            }
        }) { Text("Sign in with Microsoft (Device Code)") }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(accounts, key = { it.uuid }) { acc ->
                Card(modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("${acc.username}${if (acc.isActive) " (Active)" else ""}", style = MaterialTheme.typography.titleMedium)
                            Text("${acc.accountType} · ${acc.uuid}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                app.database.accountDao().clearActive()
                                app.database.accountDao().markActive(acc.uuid)
                            }
                        }) { Text("Use") }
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Minecraft ${installState.versionId}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        installState.statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (installState.active && installState.totalFiles > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (installState.completedFiles.toFloat() / installState.totalFiles.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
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
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${logs.size} lines · Tokens redacted", style = MaterialTheme.typography.labelMedium)
            OutlinedButton(onClick = onClear) { Text("Clear") }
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
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var downloadingApk by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var needsPermissionPrompt by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<RepoUpdateStatus?>(null) }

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
                            scope.launch {
                                checking = true
                                needsPermissionPrompt = false
                                statusMessage = "Checking public commits & rolling release on GitHub..."
                                try {
                                    val result = app.gitHubUpdater.checkForUpdates(
                                        repoSlug = repoSlug,
                                        branch = branch,
                                        installedSha = BuildConfig.GIT_COMMIT_SHA,
                                        controlsDir = File(app.chiraRootDir, "controls")
                                    )
                                    updateResult = result
                                    statusMessage = when {
                                        !result.hasNewCommit ->
                                            "Already on newest commit (${result.latestSha.take(7)})."
                                        result.apkBuiltForLatestCommit && result.apkUrl != null ->
                                            "New commit ${result.latestSha.take(7)} (${result.changedFiles.size} changed files). ChiraLaunch.apk is ready to install!"
                                        result.apkUrl != null ->
                                            "New commit ${result.latestSha.take(7)} found (${result.changedFiles.size} changed files). Latest ChiraLaunch.apk is still building in Actions or available from the previous commit."
                                        else ->
                                            "New commit ${result.latestSha.take(7)} found (${result.changedFiles.size} changed files). Push once to main so GitHub Actions publishes ChiraLaunch.apk to the 'latest' release."
                                    }
                                    onLog("[INFO] GitHub update check: latest=${result.latestSha.take(7)}, changed=${result.changedFiles.size}, syncedAssets=${result.syncedAssetCount}")
                                } catch (ex: Exception) {
                                    statusMessage = "Update check failed: ${ex.message}"
                                } finally {
                                    checking = false
                                }
                            }
                        }
                    ) {
                        Text(if (checking) "Checking..." else "Check for Updates")
                    }

                    val apkUrl = updateResult?.apkUrl
                    if (apkUrl != null) {
                        OutlinedButton(
                            enabled = !downloadingApk,
                            onClick = {
                                scope.launch {
                                    downloadingApk = true
                                    downloadProgress = 0
                                    needsPermissionPrompt = false
                                    statusMessage = "Downloading ChiraLaunch.apk..."
                                    when (val outcome = app.gitHubUpdater.downloadAndInstallApk(
                                        context = context,
                                        apkUrl = apkUrl,
                                        expectedSha256 = updateResult?.apkSha256,
                                        onProgress = { downloadProgress = it }
                                    )) {
                                        ApkInstallOutcome.InstallerLaunched -> {
                                            statusMessage = "Installer opened for ChiraLaunch.apk. Tap Install to update without losing your instances."
                                            onLog("[INFO] Launched Android package installer for ChiraLaunch.apk")
                                        }
                                        ApkInstallOutcome.NeedsInstallPermission -> {
                                            needsPermissionPrompt = true
                                            statusMessage = "Allow 'Install unknown apps' for ChiraLaunch, then tap Install ChiraLaunch.apk again."
                                        }
                                        is ApkInstallOutcome.Failed -> {
                                            statusMessage = outcome.reason
                                        }
                                    }
                                    downloadingApk = false
                                }
                            }
                        ) {
                            Text(if (downloadingApk) "Downloading $downloadProgress%" else "Install ChiraLaunch.apk")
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
                        Text("Allow App Installs in Android Settings")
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
    onOpenUpdates: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                listOf("mobileglues", "gl4es").forEach { id ->
                    if (renderer == id) Button(onClick = { onRendererChange(id) }) { Text(id) }
                    else OutlinedButton(onClick = { onRendererChange(id) }) { Text(id) }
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
                    Text("Check")
                }
            }
        }
        Text(stringResource(R.string.legal_disclaimer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

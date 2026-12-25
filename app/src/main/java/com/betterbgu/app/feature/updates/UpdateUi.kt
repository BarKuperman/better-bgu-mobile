package com.betterbgu.app.feature.updates

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.betterbgu.app.BuildConfig
import com.betterbgu.app.core.security.ExternalLinkOpener
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.core.update.*
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.feature.settings.ExpressiveRowCard
import com.betterbgu.app.feature.settings.ExpressiveRowPosition
import com.betterbgu.app.feature.settings.SettingsSectionHeader
import com.betterbgu.app.feature.settings.SettingsSwitchRow
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.StudyCardShape
import java.text.DateFormat
import java.util.Date

internal val LocalUpdates = staticCompositionLocalOf<AppUpdateManager?> { null }
internal val LocalCanAskForUpdates = compositionLocalOf { false }

@Composable
internal fun UpdateConsent() {
    val manager = LocalUpdates.current ?: return
    val state by manager.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!LocalCanAskForUpdates.current || lifecycle != Lifecycle.State.RESUMED ||
        !state.loaded || state.prefs.enabled != null
    ) return
    AlertDialog(
        onDismissRequest = { manager.setEnabled(false) },
        title = { Text("Stay up to date") },
        text = {
            Text("Check GitHub for new versions of Better BGU when you open the app, at most once every 24 hours? " +
                "You choose when to download. You can change this in Settings.")
        },
        confirmButton = { TextButton(onClick = { manager.setEnabled(true) }) { Text("Enable") } },
        dismissButton = { TextButton(onClick = { manager.setEnabled(false) }) { Text("No thanks") } },
    )
}

@Composable
private fun Progress(state: UpdateState, release: Release) {
    when (state.transfer) {
        Transfer.DOWNLOADING, Transfer.PAUSED -> {
            val fraction = (state.bytes.toFloat() / release.size).coerceIn(0f, 1f)
            val label = if (state.transfer == Transfer.PAUSED) "Paused" else "Downloading"
            Text("$label · ${(fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
        Transfer.VERIFYING -> {
            Text("Verifying update…", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        else -> Unit
    }
}

@Composable
internal fun UpdateCard(manager: AppUpdateManager, state: UpdateState) {
    val release = state.prefs.release ?: return
    val ready = state.transfer == Transfer.READY
    Surface(
        shape = StudyCardShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (ready) "${release.tag} is ready to install" else "Better BGU ${release.tag} is available",
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!state.busy) IconButton(onClick = manager::dismissCard) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Dismiss this version")
                }
            }
            Progress(state, release)
            TextButton(onClick = {
                manager.showSheet(true)
                if (ready) manager.install()
            }, enabled = !state.checking) {
                Text(if (ready) "Install now" else "View update")
            }
        }
    }
}

@Composable
internal fun UpdateSettings() {
    val manager = LocalUpdates.current
    if (manager == null) {
        Column {
            SettingsSectionHeader(title = "App updates")
            ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
                Text("Updates are available in release builds only.", Modifier.padding(16.dp))
            }
        }
        return
    }
    val state by manager.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    val prefs = state.prefs
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SettingsSectionHeader(title = "App updates")
        SettingsSwitchRow(
            title = "Automatically check for updates",
            subtitle = "Check GitHub when you open the app, at most once every 24 hours",
            checked = prefs.enabled == true, onCheckedChange = manager::setEnabled,
            icon = Icons.Outlined.Refresh, position = ExpressiveRowPosition.FIRST,
        )
        ExpressiveRowCard(position = ExpressiveRowPosition.LAST) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Installed · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                val checked = remember(prefs.lastCheck) {
                    if (prefs.lastCheck == 0L) "Never" else DateFormat.getDateTimeInstance(
                        DateFormat.MEDIUM, DateFormat.SHORT,
                    ).format(Date(prefs.lastCheck))
                }
                Text("Last checked · $checked", style = MaterialTheme.typography.bodySmall)
                state.checkResult?.let { resultText ->
                    val isFailure = resultText.startsWith("Could not", ignoreCase = true) ||
                        resultText.contains("failed", ignoreCase = true)
                    if (isFailure) {
                        com.betterbgu.app.ui.theme.InlineFormError(message = resultText)
                    } else {
                        Text(resultText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                prefs.release?.let {
                    Progress(state, it)
                    FilledTonalButton(onClick = { manager.showSheet(true) }) { Text("View update · ${it.tag}") }
                }
                OutlinedButton(enabled = !state.checking && !state.busy, onClick = { manager.check() }) {
                    Text(if (state.checking) "Checking…" else "Check for updates")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateSheet() {
    val manager = LocalUpdates.current ?: return
    val state by manager.state.collectAsStateWithLifecycle()
    val release = state.prefs.release ?: return
    if (!state.sheet) return
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) manager.install()
        else manager.installerHandled("Allow installs from Better BGU in Android settings to continue.")
    }
    LaunchedEffect(state.launchInstaller, lifecycle) {
        if (!state.launchInstaller || lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        manager.installerHandled()
        try {
            if (context.packageManager.canRequestPackageInstalls()) ApkInstaller.open(context, manager.apk)
            else permission.launch(ApkInstaller.permissionIntent(context))
        } catch (_: RuntimeException) {
            manager.installerHandled("Could not open the installer. Try again or view the release on GitHub.")
        }
    }
    val notes = remember(release.notes) { ReleaseNotes.blocks(release.notes) }
    ModalBottomSheet(
        onDismissRequest = { manager.showSheet(false) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = (LocalWindowLayoutInfo.current.heightDp * 0.9f).dp)
                .padding(horizontal = 24.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text("Better BGU ${release.tag}", style = MaterialTheme.typography.headlineSmall)
                    Text("Installed · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                    Text("${release.date} · ${formatStorageBytes(release.size)}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { ExternalLinkOpener.openWebUrl(context, release.url) }) {
                        Text("View release on GitHub")
                    }
                    Text("What's new", style = MaterialTheme.typography.titleMedium)
                }
                if (notes.isEmpty()) item { Text("Release notes haven’t been added yet.") }
                items(notes) { block ->
                    HtmlBlocksRenderer(listOf(block)) { ExternalLinkOpener.openWebUrl(context, it) }
                }
            }
            HorizontalDivider()
            Progress(state, release)
            com.betterbgu.app.ui.theme.InlineFormError(message = state.problem)
            if (!state.busy) {
                Button(onClick = manager::install, enabled = !state.checking, modifier = Modifier.fillMaxWidth()) {
                    Text(when {
                        state.transfer == Transfer.READY -> "Install now"
                        state.problem != null -> "Retry download"
                        else -> "Install update"
                    })
                }
            }
        }
    }
}

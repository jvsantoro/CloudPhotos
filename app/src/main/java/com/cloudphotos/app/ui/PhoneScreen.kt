package com.cloudphotos.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.cloudphotos.app.data.LocalMedia

private fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PhoneScreen(vm: MainViewModel, state: UiState, modifier: Modifier) {
    val ctx = LocalContext.current
    val mainPerm = mediaPermissions()[0]
    fun granted() = ctx.checkSelfPermission(mainPerm) == PackageManager.PERMISSION_GRANTED

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermission(granted())
    }
    // Ask once for notifications, so backup progress can be shown while the app is in the background.
    // The backup runs either way.
    fun notifAllowed() = Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var notifOk by remember { mutableStateOf(notifAllowed()) }
    var pendingBackup by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notifOk = notifAllowed()
        val action = pendingBackup
        pendingBackup = null
        if (action != null) action()
        else if (!ok) {
            // Android won't ask again once you've said no: open the app's notification settings instead.
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                )
            }
        }
    }
    fun startBackup(action: () -> Unit) {
        val needAsk = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needAsk) { pendingBackup = action; notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } else action()
    }
    // Re-check permission and reload phone photos every time the app comes to the front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { vm.onPermission(granted()); notifOk = notifAllowed() }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    var selected by remember { mutableStateOf(setOf<Long>()) }
    var toDelete by remember { mutableStateOf<List<LocalMedia>?>(null) }
    var toDeleteAny by remember { mutableStateOf<List<LocalMedia>?>(null) }
    var pendingDeleteCount by remember { mutableStateOf(0) }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onPhoneItemsDeleted(if (r.resultCode == Activity.RESULT_OK) pendingDeleteCount else 0)
        selected = emptySet()
    }

    fun startFreeUp(items: List<LocalMedia>) {
        if (items.isEmpty()) return
        pendingDeleteCount = items.size
        val req = MediaStore.createDeleteRequest(ctx.contentResolver, items.map { it.uri })
        deleteLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
    }

    Column(modifier.fillMaxSize()) {
        if (selected.isEmpty()) {
            TopAppBar(title = { Text("On this phone") })
        } else {
            val selItems = state.local.filter { it.id in selected }
            val safe = selItems.filter { it.id in state.backedUpIds }
            TopAppBar(
                title = { Text("${selected.size} selected") },
                navigationIcon = { IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") } },
                actions = {
                    IconButton({ val ids = selected; startBackup { vm.backupSelected(ids) }; selected = emptySet() }) { Icon(Icons.Default.CloudUpload, "Back up") }
                    IconButton({ selected = state.local.map { it.id }.toSet() }) {
                        Icon(Icons.Default.SelectAll, "Select all")
                    }
                    IconButton({ toDeleteAny = selItems }) { Icon(Icons.Default.Delete, "Delete from phone") }
                    IconButton({ toDelete = safe }, enabled = safe.isNotEmpty()) {
                        Icon(Icons.Default.CleaningServices, "Free up space")
                    }
                },
            )
        }

        if (!state.hasPermission) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Allow access to your photos and videos so they can be backed up.")
                Button({ permLauncher.launch(mediaPermissions()) }, Modifier.padding(top = 16.dp)) { Text("Allow access") }
            }
            return@Column
        }

        val total = state.local.size
        val backed = state.backedUpIds.size
        val candidates = vm.freeUpCandidates()
        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (!state.remoteLoaded) "Checking cloud…" else "$backed of $total backed up",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.backup.running) {
                    val b = state.backup
                    if (b.waiting) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Paused — will continue by itself in a moment (or when you're back online)", style = MaterialTheme.typography.bodySmall)
                    } else if (b.total > 0) {
                        LinearProgressIndicator(progress = { b.done.toFloat() / b.total }, modifier = Modifier.fillMaxWidth())
                        Text("Backing up ${b.done} of ${b.total}…", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Checking what needs backing up…", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!notifOk) {
                        Text(
                            "Notifications are off, so you won't see backup progress outside the app.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton({ notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Turn on notifications")
                        }
                    }
                    if (!b.foreground && b.foregroundError != null) {
                        Text(
                            "Android didn't allow the background notification, so the backup may pause when you " +
                                "leave the app. Reason: ${b.foregroundError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.backup.running) {
                        OutlinedButton({ vm.pauseBackup() }) {
                            Icon(Icons.Default.Pause, null); Text("  Pause")
                        }
                    } else {
                        Button({ startBackup { vm.backupAll() } }, enabled = state.remoteLoaded && backed < total) {
                            Icon(Icons.Default.CloudUpload, null); Text("  Back up now")
                        }
                    }
                    FilledTonalButton({ toDelete = candidates }, enabled = candidates.isNotEmpty() && !state.backup.running) {
                        Icon(Icons.Default.CleaningServices, null); Text("  Free up space")
                    }
                }
            }
        }

        val sections = remember(state.local) { groupByMonth(state.local) { it.takenMillis } }
        LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.fillMaxSize()) {
            sections.forEach { (month, group) ->
                item(key = "h-$month", span = { GridItemSpan(maxLineSpan) }) {
                    Text(month, Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall)
                }
                items(group, key = { it.id }) { m ->
                    val isSel = m.id in selected
                    Box(
                        Modifier.aspectRatio(1f).padding(1.dp)
                            .then(if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
                            .combinedClickable(
                                onClick = { if (selected.isNotEmpty()) selected = if (isSel) selected - m.id else selected + m.id },
                                onLongClick = { selected = selected + m.id },
                            )
                    ) {
                        AsyncImage(model = m.uri, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (m.isVideo) Icon(Icons.Default.PlayCircle, null, Modifier.align(Alignment.Center), tint = Color.White)
                        if (m.id in state.backedUpIds) Icon(
                            Icons.Default.CloudDone, "Backed up",
                            Modifier.align(Alignment.BottomEnd).padding(4.dp).size(20.dp).background(Color(0x66000000), CircleShape).padding(2.dp),
                            tint = Color.White,
                        )
                        if (isSel) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopStart).padding(4.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    toDeleteAny?.let { items ->
        val notBackedUp = items.count { it.id !in state.backedUpIds }
        AlertDialog(
            onDismissRequest = { toDeleteAny = null },
            title = { Text("Delete from phone?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Delete ${items.size} item(s) (${formatSize(items.sumOf { it.size })}) from this phone. This can't be undone.")
                    if (notBackedUp > 0) Text(
                        if (notBackedUp == items.size)
                            "None of these are backed up. They will be gone for good."
                        else
                            "$notBackedUp of these are NOT backed up and will be gone for good. " +
                                "The other ${items.size - notBackedUp} stay safe in the Cloud tab.",
                        color = MaterialTheme.colorScheme.error,
                    ) else Text("All of them are backed up and stay in the Cloud tab.")
                }
            },
            confirmButton = { TextButton({ toDeleteAny = null; startFreeUp(items) }) { Text("Delete") } },
            dismissButton = { TextButton({ toDeleteAny = null }) { Text("Cancel") } },
        )
    }

    toDelete?.let { items ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Free up space?") },
            text = {
                Text(
                    "Delete ${items.size} item(s) (${formatSize(items.sumOf { it.size })}) from this phone.\n\n" +
                        "They are safely backed up and stay in the Cloud tab, where you can view or download them any time."
                )
            },
            confirmButton = { TextButton({ toDelete = null; startFreeUp(items) }) { Text("Delete from phone") } },
            dismissButton = { TextButton({ toDelete = null }) { Text("Cancel") } },
        )
    }
}

package com.cloudphotos.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudphotos.app.data.RemotePhoto

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ViewerScreen(vm: MainViewModel, state: UiState, items: List<RemotePhoto>, startIndex: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val pager = rememberPagerState(initialPage = startIndex) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var shareMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<RemotePhoto?>(null) }
    var addToAlbum by remember { mutableStateOf<RemotePhoto?>(null) }
    val current = items.getOrNull(pager.currentPage.coerceAtMost(items.lastIndex))

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { items[it].fileId }) { page ->
            val p = items[page]
            Box(Modifier.fillMaxSize()) {
                ZoomableCloudImage(vm, state, p, onZoomChange = { if (page == pager.currentPage) zoomed = it })
                if (p.isVideo) {
                    IconButton(
                        {
                            vm.openVideo(p) { url ->
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*"))
                                }
                            }
                        },
                        Modifier.align(Alignment.Center).size(96.dp),
                    ) { Icon(Icons.Default.PlayCircle, "Play", Modifier.size(80.dp), tint = Color.White) }
                }
            }
        }

        // Top bar
        Row(
            Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Text(current?.displayName ?: "", color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
        }

        // Bottom bar
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000)).navigationBarsPadding()) {
            state.busy?.let { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (showInfo && current != null) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(current.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall)
                    Text(dateLabel(current.takenMillis), color = Color.White)
                    Text("${formatSize(current.size)} · ${current.contentType}", color = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                Box {
                    IconButton({ shareMenu = true }) { Icon(Icons.Default.Share, "Share", tint = Color.White) }
                    DropdownMenu(shareMenu, { shareMenu = false }) {
                        DropdownMenuItem(text = { Text("Send the photo") }, onClick = {
                            shareMenu = false
                            current?.let { p -> vm.prepareShareFiles(listOf(p)) { uris, mime -> shareFiles(ctx, uris, mime) } }
                        })
                        DropdownMenuItem(text = { Text("Share a link (works 7 days)") }, onClick = {
                            shareMenu = false
                            current?.let { p -> vm.prepareShareLinks(listOf(p)) { shareText(ctx, it) } }
                        })
                    }
                }
                IconButton({ current?.let { vm.downloadRemote(listOf(it)) } }) { Icon(Icons.Default.Download, "Download", tint = Color.White) }
                IconButton({ addToAlbum = current }) { Icon(Icons.Default.LibraryAdd, "Add to album", tint = Color.White) }
                IconButton({ showInfo = !showInfo }) { Icon(Icons.Default.Info, "Info", tint = Color.White) }
                IconButton({ confirmDelete = current }) { Icon(Icons.Default.Delete, "Delete", tint = Color.White) }
            }
        }
    }

    addToAlbum?.let { p ->
        AddToAlbumDialog(
            albums = state.albums,
            count = 1,
            onPick = { a -> vm.addToAlbum(a.id, listOf(p.fileName)); addToAlbum = null },
            onNew = { name -> vm.createAlbum(name, listOf(p.fileName)); addToAlbum = null },
            onDismiss = { addToAlbum = null },
        )
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete from cloud?") },
            text = { Text("Permanently delete \"${p.displayName}\" from your cloud storage. This can't be undone.") },
            confirmButton = {
                TextButton({
                    confirmDelete = null
                    if (items.size <= 1) onClose()
                    vm.deleteRemote(listOf(p))
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

/** Double-tap to zoom in/out; pinch and drag while zoomed. */
@Composable
private fun ZoomableCloudImage(vm: MainViewModel, state: UiState, p: RemotePhoto, onZoomChange: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val token = state.session?.token
    Box(
        Modifier.fillMaxSize()
            .pointerInput(p.fileId) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero; onZoomChange(false) }
                    else { scale = 2.5f; onZoomChange(true) }
                })
            }
            .then(
                if (scale > 1f) Modifier.pointerInput("zoom-${p.fileId}") {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                        if (scale == 1f) onZoomChange(false)
                    }
                } else Modifier
            )
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
    ) {
        // Small preview first (already cached from the grid), then the full photo on top.
        CloudImage(vm.thumbUrl(p), token, Modifier.fillMaxSize(), ContentScale.Fit)
        if (!p.isVideo) CloudImage(vm.fullUrl(p), token, Modifier.fillMaxSize(), ContentScale.Fit)
    }
}

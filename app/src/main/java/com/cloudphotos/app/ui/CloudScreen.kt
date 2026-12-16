package com.cloudphotos.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudphotos.app.data.RemotePhoto

/**
 * The Cloud tab: all photos (with search), or albums.
 * [onOpen] opens the full-screen viewer: album id (null = all photos / search results) and position.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CloudScreen(
    vm: MainViewModel,
    state: UiState,
    visible: List<RemotePhoto>,
    modifier: Modifier,
    openAlbumId: String?,
    onOpenAlbum: (String?) -> Unit,
    onOpen: (String?, Int) -> Unit,
) {
    val ctx = LocalContext.current
    var view by rememberSaveable { mutableStateOf(0) }            // 0 = Photos, 1 = Albums
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf<List<RemotePhoto>?>(null) }
    var addToAlbum by remember { mutableStateOf<List<RemotePhoto>?>(null) }
    var newAlbum by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDeleteAlbum by remember { mutableStateOf(false) }
    var albumMenu by remember { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(state.filter.active) }

    val album = state.albums.firstOrNull { it.id == openAlbumId }
    val shown = remember(album, state.remote, visible) { if (album != null) vm.albumPhotos(state, album) else visible }
    val selItems = state.remote.filter { it.fileId in selected }
    val indexOf = remember(shown) { shown.withIndex().associate { it.value.fileId to it.index } }

    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    BackHandler(enabled = selected.isEmpty() && album != null) { onOpenAlbum(null) }

    Column(modifier.fillMaxSize()) {
        when {
            selected.isNotEmpty() -> TopAppBar(
                title = { Text("${selected.size} selected") },
                navigationIcon = { IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") } },
                actions = {
                    IconButton({ addToAlbum = selItems }) { Icon(Icons.Default.LibraryAdd, "Add to album") }
                    if (album != null) IconButton({
                        vm.removeFromAlbum(album.id, selItems.map { it.fileName }); selected = emptySet()
                    }) { Icon(Icons.Default.RemoveCircleOutline, "Remove from album") }
                    IconButton({ vm.prepareShareFiles(selItems) { uris, mime -> shareFiles(ctx, uris, mime) }; selected = emptySet() }) {
                        Icon(Icons.Default.Share, "Share")
                    }
                    IconButton({ vm.prepareShareLinks(selItems) { shareText(ctx, it) }; selected = emptySet() }) {
                        Icon(Icons.Default.Link, "Share link")
                    }
                    IconButton({ vm.downloadRemote(selItems); selected = emptySet() }) { Icon(Icons.Default.Download, "Download") }
                    IconButton({ confirmDelete = selItems }) { Icon(Icons.Default.Delete, "Delete") }
                },
            )
            album != null -> TopAppBar(
                title = {
                    Column {
                        Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${shown.size} item${if (shown.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = { IconButton({ onOpenAlbum(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to albums") } },
                actions = {
                    Box {
                        IconButton({ albumMenu = true }) { Icon(Icons.Default.MoreVert, "Album options") }
                        DropdownMenu(albumMenu, { albumMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Rename album") },
                                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                                onClick = { albumMenu = false; renaming = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete album") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = { albumMenu = false; confirmDeleteAlbum = true },
                            )
                        }
                    }
                },
            )
            else -> {
                TopAppBar(
                    title = { Text("Cloud") },
                    actions = {
                        if (view == 0) IconButton({
                            if (showSearch) vm.setFilter(CloudFilter())   // closing search clears it
                            showSearch = !showSearch
                        }) { Icon(if (showSearch) Icons.Default.SearchOff else Icons.Default.Search, "Search") }
                    },
                )
                TabRow(selectedTabIndex = view) {
                    Tab(view == 0, { view = 0 }, text = { Text("Photos") })
                    Tab(view == 1, { view = 1 }, text = { Text("Albums" + if (state.albums.isEmpty()) "" else " (${state.albums.size})") })
                }
                if (view == 0 && showSearch) SearchBar(vm, state, visible.size)
            }
        }
        state.busy?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        }

        PullToRefreshBox(isRefreshing = state.loadingRemote, onRefresh = { vm.refreshRemote() }, modifier = Modifier.fillMaxSize()) {
            if (album == null && view == 1) {
                AlbumsGrid(vm, state, onOpen = { onOpenAlbum(it.id) }, onNew = { newAlbum = true })
            } else {
                when {
                    album != null && shown.isEmpty() -> Message(
                        "This album is empty.",
                        "Go back to Photos, long-press the photos you want, then tap the Add to album icon.",
                    )
                    album == null && state.remoteLoaded && state.remote.isEmpty() ->
                        Message("Nothing backed up yet.", "Go to “On phone” and tap Back up now.")
                    album == null && state.remoteLoaded && visible.isEmpty() -> Message("No photos match your search.", null)
                }
                PhotoGrid(vm, state, shown, selected,
                    onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                    onOpen = { p -> onOpen(album?.id, indexOf[p.fileId] ?: 0) })
            }
        }
    }

    confirmDelete?.let { items ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete from cloud?") },
            text = {
                Text(
                    "Permanently delete ${items.size} item(s) from your cloud storage. This can't be undone. " +
                        "They will also be removed from any albums. Copies still on your phone are not affected." +
                        if (album != null) "\n\nTo take them out of this album only, use Remove from album instead." else ""
                )
            },
            confirmButton = { TextButton({ vm.deleteRemote(items); confirmDelete = null; selected = emptySet() }) { Text("Delete") } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } },
        )
    }

    addToAlbum?.let { items ->
        val names = items.map { it.fileName }
        AddToAlbumDialog(
            albums = state.albums,
            count = items.size,
            onPick = { a -> vm.addToAlbum(a.id, names); addToAlbum = null; selected = emptySet() },
            onNew = { name -> vm.createAlbum(name, names); addToAlbum = null; selected = emptySet() },
            onDismiss = { addToAlbum = null },
        )
    }

    if (newAlbum) AlbumNameDialog("New album", "", "Create", onConfirm = { vm.createAlbum(it); newAlbum = false }, onDismiss = { newAlbum = false })

    if (renaming && album != null) AlbumNameDialog(
        "Rename album", album.name, "Rename",
        onConfirm = { vm.renameAlbum(album.id, it); renaming = false },
        onDismiss = { renaming = false },
    )

    if (confirmDeleteAlbum && album != null) AlertDialog(
        onDismissRequest = { confirmDeleteAlbum = false },
        title = { Text("Delete album?") },
        text = { Text("Delete the album \"${album.name}\". The photos in it are not deleted; they stay in your cloud.") },
        confirmButton = {
            TextButton({ confirmDeleteAlbum = false; onOpenAlbum(null); vm.deleteAlbum(album.id) }) { Text("Delete album") }
        },
        dismissButton = { TextButton({ confirmDeleteAlbum = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Message(title: String, detail: String?) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}

/** Photos by month; tap to open, long-press to select. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(
    vm: MainViewModel,
    state: UiState,
    photos: List<RemotePhoto>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onOpen: (RemotePhoto) -> Unit,
) {
    val sections = remember(photos) { groupByMonth(photos) { it.takenMillis } }
    val token = state.session?.token
    LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.fillMaxSize()) {
        sections.forEach { (month, group) ->
            item(key = "h-$month", span = { GridItemSpan(maxLineSpan) }) {
                Text(month, Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall)
            }
            items(group, key = { it.fileId }) { p ->
                val isSel = p.fileId in selected
                Box(
                    Modifier.aspectRatio(1f).padding(1.dp)
                        .then(if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
                        .combinedClickable(
                            onClick = { if (selected.isNotEmpty()) onToggle(p.fileId) else onOpen(p) },
                            onLongClick = { if (!isSel) onToggle(p.fileId) },
                        )
                ) {
                    CloudImage(vm.thumbUrl(p), token, Modifier.fillMaxSize())
                    if (p.isVideo) Icon(Icons.Default.PlayCircle, null, Modifier.align(Alignment.Center), tint = Color.White)
                    if (isSel) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopStart).padding(4.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** Keyword box plus Year and Month pickers; any combination works. */
@Composable
private fun SearchBar(vm: MainViewModel, state: UiState, resultCount: Int) {
    val f = state.filter
    val years = remember(state.remote) { vm.cloudYears(state) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = f.query,
            onValueChange = { vm.setFilter(f.copy(query = it)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search: dog, beach, Christmas, receipt…") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (f.query.isNotEmpty()) IconButton({ vm.setFilter(f.copy(query = "")) }) { Icon(Icons.Default.Close, "Clear") }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PickerChip(
                label = f.year?.toString() ?: "Any year",
                selected = f.year != null,
                options = listOf("Any year") + years.map { it.toString() },
            ) { i -> vm.setFilter(f.copy(year = if (i == 0) null else years[i - 1])) }
            PickerChip(
                label = f.month?.let { MONTHS[it - 1] } ?: "Any month",
                selected = f.month != null,
                options = listOf("Any month") + MONTHS,
            ) { i -> vm.setFilter(f.copy(month = if (i == 0) null else i)) }
            if (f.active) TextButton({ vm.setFilter(CloudFilter()) }) { Text("Clear all") }
        }
        if (f.active) Text("$resultCount found", style = MaterialTheme.typography.bodySmall)
        val total = state.remote.size
        if (f.query.isNotBlank() && total > 0 && state.indexedCount < total) {
            Text(
                "Still learning what's in your photos: ${state.indexedCount.coerceAtMost(total)} of $total done. " +
                    "Runs on Wi-Fi; until it finishes, some matches may be missing.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerChip(label: String, selected: Boolean, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
        )
        DropdownMenu(open, { open = false }) {
            options.forEachIndexed { i, o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(i) })
            }
        }
    }
}

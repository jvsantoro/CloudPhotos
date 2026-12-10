package com.cloudphotos.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.cloudphotos.app.data.RemotePhoto

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CloudScreen(vm: MainViewModel, state: UiState, visible: List<RemotePhoto>, modifier: Modifier, onOpen: (Int) -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf<List<RemotePhoto>?>(null) }
    val selItems = state.remote.filter { it.fileId in selected }
    val indexOf = remember(visible) { visible.withIndex().associate { it.value.fileId to it.index } }
    var showSearch by rememberSaveable { mutableStateOf(state.filter.active) }

    Column(modifier.fillMaxSize()) {
        if (selected.isEmpty()) {
            TopAppBar(
                title = { Text("Cloud") },
                actions = {
                    IconButton({
                        if (showSearch) vm.setFilter(CloudFilter())   // closing search clears it
                        showSearch = !showSearch
                    }) { Icon(if (showSearch) Icons.Default.SearchOff else Icons.Default.Search, "Search") }
                },
            )
            if (showSearch) SearchBar(vm, state, visible.size)
        } else {
            TopAppBar(
                title = { Text("${selected.size} selected") },
                navigationIcon = { IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") } },
                actions = {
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
        }
        state.busy?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        }

        PullToRefreshBox(isRefreshing = state.loadingRemote, onRefresh = { vm.refreshRemote() }, modifier = Modifier.fillMaxSize()) {
            if (state.remoteLoaded && state.remote.isNotEmpty() && visible.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No photos match your search.")
                }
            }
            if (state.remoteLoaded && state.remote.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nothing backed up yet.")
                    Text("Go to “On phone” and tap Back up now.", style = MaterialTheme.typography.bodySmall)
                }
            }
            val sections = remember(visible) { groupByMonth(visible) { it.takenMillis } }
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
                                    onClick = {
                                        if (selected.isNotEmpty()) selected = if (isSel) selected - p.fileId else selected + p.fileId
                                        else onOpen(indexOf[p.fileId] ?: 0)
                                    },
                                    onLongClick = { selected = selected + p.fileId },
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
    }

    confirmDelete?.let { items ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete from cloud?") },
            text = { Text("Permanently delete ${items.size} item(s) from your cloud storage. This can't be undone. Copies still on your phone are not affected.") },
            confirmButton = { TextButton({ vm.deleteRemote(items); confirmDelete = null; selected = emptySet() }) { Text("Delete") } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } },
        )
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

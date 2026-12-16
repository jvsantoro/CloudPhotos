package com.cloudphotos.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun AppRoot(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(0) }
    var viewerIndex by rememberSaveable { mutableStateOf(-1) }
    var openAlbumId by rememberSaveable { mutableStateOf<String?>(null) }   // album shown in the Cloud tab
    var viewerAlbumId by rememberSaveable { mutableStateOf<String?>(null) } // null = all photos / search results

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    if (!state.configured) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
            SetupScreen(Modifier.padding(pad)) { id, key, bucket, done -> vm.saveCredentials(id, key, bucket, done) }
        }
        return
    }

    // Cloud photos matching the current search; the grid and the full-screen viewer both use it.
    val visible = remember(state.remote, state.filter, state.indexedCount) { vm.visibleRemote(state) }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.PhoneAndroid, null) }, label = { Text("On phone") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Cloud, null) }, label = { Text("Cloud") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
                }
            },
        ) { pad ->
            val m = Modifier.padding(pad)
            when (tab) {
                0 -> PhoneScreen(vm, state, m)
                1 -> CloudScreen(
                    vm, state, visible, m,
                    openAlbumId = openAlbumId,
                    onOpenAlbum = { openAlbumId = it },
                    onOpen = { albumId, index -> viewerAlbumId = albumId; viewerIndex = index },
                )
                else -> SettingsScreen(vm, state, m)
            }
        }
        val viewerAlbum = state.albums.firstOrNull { it.id == viewerAlbumId }
        val viewerItems = remember(viewerAlbum, state.remote, visible) {
            if (viewerAlbum != null) vm.albumPhotos(state, viewerAlbum) else visible
        }
        if (viewerIndex >= 0 && viewerItems.isNotEmpty()) {
            BackHandler { viewerIndex = -1 }
            ViewerScreen(vm, state, viewerItems, viewerIndex.coerceAtMost(viewerItems.lastIndex), onClose = { viewerIndex = -1 })
        }
    }
}

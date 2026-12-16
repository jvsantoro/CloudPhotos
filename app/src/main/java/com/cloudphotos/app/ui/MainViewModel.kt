package com.cloudphotos.app.ui

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cloudphotos.app.CloudPhotosApp
import com.cloudphotos.app.data.Album
import com.cloudphotos.app.data.B2Client
import com.cloudphotos.app.data.B2Credentials
import com.cloudphotos.app.data.BackupWorker
import com.cloudphotos.app.data.IndexWorker
import com.cloudphotos.app.data.LocalMedia
import com.cloudphotos.app.data.LocalMediaSource
import com.cloudphotos.app.data.RemotePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [waiting]: paused, and will resume by itself (e.g. no connection yet).
 * [foreground]: running with a notification, so Android keeps it going.
 * [foregroundError]: why Android refused the notification, if it did.
 */
data class BackupProgress(
    val running: Boolean,
    val done: Int,
    val total: Int,
    val waiting: Boolean = false,
    val foreground: Boolean = true,
    val foregroundError: String? = null,
)

/** Cloud tab search. [month] is 1–12; null means any. All words in [query] must match. */
data class CloudFilter(val query: String = "", val year: Int? = null, val month: Int? = null) {
    val active get() = query.isNotBlank() || year != null || month != null
}

data class UiState(
    val configured: Boolean = false,
    val hasPermission: Boolean = false,
    val local: List<LocalMedia> = emptyList(),
    val remote: List<RemotePhoto> = emptyList(),
    val backedUpIds: Set<Long> = emptySet(),
    val remoteLoaded: Boolean = false,
    val loadingRemote: Boolean = false,
    val busy: String? = null,                 // e.g. "Deleting 3 items…"
    val backup: BackupProgress = BackupProgress(false, 0, 0),
    val session: B2Client.Session? = null,
    val autoBackup: Boolean = false,
    val filter: CloudFilter = CloudFilter(),
    val indexedCount: Int = 0,          // cloud photos made searchable so far
    val albums: List<Album> = emptyList(),
    val albumsLoaded: Boolean = false,
    val wifiOnly: Boolean = true,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as CloudPhotosApp).repository
    private val settings = repo.settings
    private val index = (app as CloudPhotosApp).searchIndex

    private val _state = MutableStateFlow(
        UiState(
            configured = settings.credentials() != null,
            autoBackup = settings.autoBackup,
            wifiOnly = settings.wifiOnly,
        )
    )
    val state = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    init {
        if (_state.value.configured) {
            refreshRemote()
            IndexWorker.enqueue(app)
        }
        viewModelScope.launch { index.count.collect { n -> _state.update { it.copy(indexedCount = n) } } }
        viewModelScope.launch {
            var wasRunning = false
            WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(BackupWorker.MANUAL).collect { infos ->
                val info = infos.firstOrNull() ?: return@collect
                val running = info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED
                val p = info.progress
                _state.update {
                    it.copy(
                        backup = BackupProgress(
                            running = running,
                            done = p.getInt(BackupWorker.KEY_DONE, 0),
                            total = p.getInt(BackupWorker.KEY_TOTAL, 0),
                            waiting = info.state == WorkInfo.State.ENQUEUED && info.runAttemptCount > 0,
                            foreground = p.getBoolean(BackupWorker.KEY_FOREGROUND, true),
                            foregroundError = p.getString(BackupWorker.KEY_FG_ERROR),
                        )
                    )
                }
                if (wasRunning && info.state.isFinished) {
                    when (info.state) {
                        WorkInfo.State.SUCCEEDED -> {
                            val ok = info.outputData.getInt(BackupWorker.KEY_DONE, 0)
                            val failed = info.outputData.getInt(BackupWorker.KEY_FAILED, 0)
                            say(if (failed == 0) "Backup complete: $ok uploaded" else "Backup done: $ok uploaded, $failed failed")
                        }
                        WorkInfo.State.FAILED -> say("Backup failed: " + (info.outputData.getString(BackupWorker.KEY_ERROR) ?: "unknown error"))
                        WorkInfo.State.CANCELLED -> say("Backup paused. Tap Back up now to continue where it left off.")
                        else -> {}
                    }
                    refreshRemote()
                }
                wasRunning = running
            }
        }
        // Add each photo to the cloud list as soon as its upload finishes (backed-up count,
        // storage used and the Cloud tab all update live).
        viewModelScope.launch {
            repo.uploads.collect { p ->
                _state.update { st ->
                    if (st.remote.any { it.fileName == p.fileName }) st
                    else st.copy(remote = (st.remote + p).sortedByDescending { it.takenMillis })
                }
                recomputeBackedUp()
            }
        }
    }

    private fun say(msg: String) { _messages.tryEmit(msg) }

    private fun friendly(e: Throwable) = e.message ?: e.javaClass.simpleName

    // ---- setup ----

    /** The saved Backblaze details, for showing and editing in Settings. */
    fun credentials(): B2Credentials? = settings.credentials()

    fun saveCredentials(keyId: String, appKey: String, bucket: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val previous = settings.credentials()
            settings.saveCredentials(B2Credentials(keyId, appKey, bucket))
            repo.b2.reset()
            try {
                val s = repo.b2.session(force = true)
                _state.update { it.copy(configured = true, session = s) }
                say("Connected to bucket \"${s.bucketName}\"")
                IndexWorker.enqueue(getApplication<Application>())
                refreshRemote()
                onDone(true)
            } catch (e: Exception) {
                // Editing: put back the details that worked. First setup: nothing to keep.
                if (previous != null) settings.saveCredentials(previous) else settings.clearCredentials()
                repo.b2.reset()
                say("Could not connect: ${friendly(e)}" + if (previous != null) ". Your previous details were kept." else "")
                onDone(false)
            }
        }
    }

    fun signOut() {
        settings.clearCredentials()
        repo.b2.reset()
        BackupWorker.schedule(getApplication<Application>(), false, true)
        _state.update { UiState(hasPermission = it.hasPermission, local = it.local) }
    }

    fun setAutoBackup(enabled: Boolean, wifiOnly: Boolean) {
        settings.autoBackup = enabled
        settings.wifiOnly = wifiOnly
        BackupWorker.schedule(getApplication<Application>(), enabled, wifiOnly)
        _state.update { it.copy(autoBackup = enabled, wifiOnly = wifiOnly) }
    }

    // ---- loading ----

    fun onPermission(granted: Boolean) {
        _state.update { it.copy(hasPermission = granted) }
        if (granted) refreshLocal()
    }

    fun refreshLocal() {
        if (!_state.value.hasPermission) return
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { LocalMediaSource.query(getApplication<Application>()) }
            _state.update { it.copy(local = items) }
            recomputeBackedUp()
        }
    }

    fun refreshRemote() {
        if (!_state.value.configured) return
        viewModelScope.launch {
            _state.update { it.copy(loadingRemote = true) }
            try {
                val s = repo.b2.session()
                val list = repo.listRemote()
                _state.update { it.copy(remote = list, session = s, remoteLoaded = true) }
                recomputeBackedUp()
                loadAlbums()
            } catch (e: Exception) {
                say("Could not load cloud photos: ${friendly(e)}")
            } finally {
                _state.update { it.copy(loadingRemote = false) }
            }
        }
    }

    private fun recomputeBackedUp() {
        val s = _state.value
        val byName = s.remote.associateBy { it.fileName }
        val ids = s.local.filter { repo.isBackedUp(it, byName) }.map { it.id }.toSet()
        _state.update { it.copy(backedUpIds = ids) }
    }

    // ---- phone actions ----

    fun backupAll() = BackupWorker.runNow(getApplication<Application>())

    /** Stops the running backup. Starting it again skips everything already uploaded. */
    fun pauseBackup() {
        WorkManager.getInstance(getApplication<Application>()).cancelUniqueWork(BackupWorker.MANUAL)
    }

    fun backupSelected(ids: Collection<Long>) = BackupWorker.runNow(getApplication<Application>(), ids.toLongArray())

    /** Phone items that are confirmed to be safely in the cloud (only valid once the cloud list loaded). */
    fun freeUpCandidates(): List<LocalMedia> {
        val s = _state.value
        if (!s.remoteLoaded) return emptyList()
        return s.local.filter { it.id in s.backedUpIds }
    }

    fun onPhoneItemsDeleted(count: Int) {
        if (count > 0) say("Deleted $count item(s) from this phone")
        refreshLocal()
    }

    // ---- cloud actions ----

    private fun runBusy(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = label) }
            try { block() } catch (e: Exception) { say(friendly(e)) } finally { _state.update { it.copy(busy = null) } }
        }
    }

    fun deleteRemote(items: List<RemotePhoto>) = runBusy("Deleting ${items.size} from cloud…") {
        var n = 0
        for (p in items) { repo.delete(p); index.remove(p.fileName); n++ }
        val ids = items.map { it.fileId }.toSet()
        _state.update { st -> st.copy(remote = st.remote.filterNot { it.fileId in ids }) }
        recomputeBackedUp()
        val names = items.map { it.fileName }.toSet()
        if (_state.value.albums.any { a -> a.files.any { it in names } }) {
            mutateAlbums { list -> list.map { a -> a.copy(files = a.files.filterNot { it in names }) } }
        }
        say("Deleted $n item(s) from the cloud")
    }

    fun downloadRemote(items: List<RemotePhoto>) = runBusy("Downloading ${items.size}…") {
        for (p in items) repo.downloadToPhone(p)
        say("Saved ${items.size} item(s) to Pictures/Cloud Photos")
        refreshLocal()
    }

    /** Downloads the files and hands back content:// URIs for a share sheet. */
    fun prepareShareFiles(items: List<RemotePhoto>, onReady: (List<Uri>, String) -> Unit) = runBusy("Preparing to share…") {
        repo.clearShareCache()
        val ctx = getApplication<Application>()
        val uris = items.map { p ->
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", repo.downloadForSharing(p))
        }
        val mime = when {
            items.all { it.isVideo } -> "video/*"
            items.none { it.isVideo } -> "image/*"
            else -> "*/*"
        }
        onReady(uris, mime)
    }

    fun prepareShareLinks(items: List<RemotePhoto>, onReady: (String) -> Unit) = runBusy("Creating link…") {
        val links = items.map { repo.shareLink(it) }
        onReady(links.joinToString("\n"))
    }

    fun openVideo(p: RemotePhoto, onReady: (String) -> Unit) = runBusy("Opening video…") {
        onReady(repo.b2.shareLink(p.fileName, seconds = 3600))
    }

    // ---- albums ----

    private val albumLock = Mutex()

    private suspend fun loadAlbums() {
        try {
            val albums = repo.loadAlbums()
            _state.update { it.copy(albums = albums, albumsLoaded = true) }
        } catch (e: Exception) {
            say("Could not load albums: ${friendly(e)}")
        }
    }

    /**
     * Applies [change] to the album list and saves it to the cloud, one change at a time.
     * Albums are always loaded first, so a save can never wipe out albums that failed to load.
     */
    private fun mutateAlbums(done: String? = null, change: (List<Album>) -> List<Album>) {
        viewModelScope.launch {
            albumLock.withLock {
                try {
                    if (!_state.value.albumsLoaded) {
                        val loaded = repo.loadAlbums()
                        _state.update { it.copy(albums = loaded, albumsLoaded = true) }
                    }
                    val before = _state.value.albums
                    val after = change(before)
                    if (after == before) return@withLock
                    _state.update { it.copy(albums = after) }
                    try {
                        repo.saveAlbums(after)
                        done?.let { say(it) }
                    } catch (e: Exception) {
                        _state.update { it.copy(albums = before) }
                        throw e
                    }
                } catch (e: Exception) {
                    say("Could not save albums: ${friendly(e)}")
                }
            }
        }
    }

    fun createAlbum(name: String, files: List<String> = emptyList()) {
        val clean = name.trim().ifEmpty { "New album" }
        mutateAlbums(if (files.isEmpty()) "Created album \"$clean\"" else "Added ${files.size} to new album \"$clean\"") { list ->
            list + Album(java.util.UUID.randomUUID().toString(), clean, System.currentTimeMillis(), files.distinct())
        }
    }

    fun renameAlbum(id: String, name: String) {
        val clean = name.trim().ifEmpty { return }
        mutateAlbums { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
    }

    fun deleteAlbum(id: String) {
        val name = _state.value.albums.firstOrNull { it.id == id }?.name ?: "album"
        mutateAlbums("Deleted album \"$name\". The photos are still in your cloud.") { list -> list.filterNot { it.id == id } }
    }

    fun addToAlbum(id: String, files: List<String>) {
        val album = _state.value.albums.firstOrNull { it.id == id } ?: return
        val added = files.distinct().count { it !in album.files }
        mutateAlbums(
            if (added == 0) null else "Added $added to \"${album.name}\""
        ) { list -> list.map { a -> if (a.id == id) a.copy(files = a.files + files.filter { it !in a.files }.distinct()) else a } }
        if (added == 0) say("Already in \"${album.name}\"")
    }

    fun removeFromAlbum(id: String, files: List<String>) {
        val set = files.toSet()
        mutateAlbums("Removed ${set.size} from the album. They're still in your cloud.") { list ->
            list.map { a -> if (a.id == id) a.copy(files = a.files.filterNot { it in set }) else a }
        }
    }

    /** The cloud photos in [album], newest first (skipping any that were deleted). */
    fun albumPhotos(s: UiState, album: Album): List<RemotePhoto> {
        val byName = s.remote.associateBy { it.fileName }
        return album.files.mapNotNull { byName[it] }.sortedByDescending { it.takenMillis }
    }

    // ---- search ----

    fun setFilter(f: CloudFilter) = _state.update { it.copy(filter = f) }

    /** Cloud photos matching the search (all of them when no search is set). */
    fun visibleRemote(s: UiState): List<RemotePhoto> {
        val f = s.filter
        if (!f.active) return s.remote
        val words = f.query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val cal = java.util.Calendar.getInstance()
        return s.remote.filter { p ->
            cal.timeInMillis = p.takenMillis
            (f.year == null || cal.get(java.util.Calendar.YEAR) == f.year) &&
                (f.month == null || cal.get(java.util.Calendar.MONTH) + 1 == f.month) &&
                (words.isEmpty() || run {
                    val text = (index.get(p.fileName) ?: "") + " " + p.displayName.lowercase()
                    words.all { text.contains(it) }
                })
        }
    }

    /** Years that have cloud photos, newest first. */
    fun cloudYears(s: UiState): List<Int> {
        val cal = java.util.Calendar.getInstance()
        return s.remote.map { cal.timeInMillis = it.takenMillis; cal.get(java.util.Calendar.YEAR) }.distinct().sortedDescending()
    }

    fun thumbUrl(p: RemotePhoto): String? {
        val s = _state.value.session ?: return null
        return repo.b2.fileUrl(s, if (p.thumbId != null) p.thumbName else p.fileName)
    }

    fun fullUrl(p: RemotePhoto): String? {
        val s = _state.value.session ?: return null
        return repo.b2.fileUrl(s, p.fileName)
    }
}

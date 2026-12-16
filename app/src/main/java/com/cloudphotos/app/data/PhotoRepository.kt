package com.cloudphotos.app.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A photo or video stored in the cloud. */
data class RemotePhoto(
    val fileId: String,
    val fileName: String,
    val displayName: String,
    val size: Long,
    val contentType: String,
    val takenMillis: Long,
    val thumbId: String?,
) {
    val isVideo get() = contentType.startsWith("video/")
    val thumbName get() = PhotoRepository.thumbNameFor(fileName)
}

/**
 * Cloud layout in the bucket:
 *   photos/2026/12/1765300000000_IMG_1234.jpg   the original file
 *   thumbs/2026/12/1765300000000_IMG_1234.jpg.jpg   a small preview, so browsing is fast and cheap
 */
class PhotoRepository(private val context: Context, val b2: B2Client, val settings: AppSettings) {

    /** Each finished upload, so the screens update live without asking the cloud again. */
    private val _uploads = MutableSharedFlow<RemotePhoto>(extraBufferCapacity = 256)
    val uploads = _uploads.asSharedFlow()

    suspend fun listRemote(): List<RemotePhoto> =
        b2.listAll(PHOTOS).map { f ->
            val base = f.fileName.substringAfterLast('/')
            val taken = base.substringBefore('_').toLongOrNull() ?: (f.uploadTimestamp)
            RemotePhoto(
                fileId = f.fileId,
                fileName = f.fileName,
                displayName = if (base.contains('_')) base.substringAfter('_') else base,
                size = f.size,
                contentType = f.contentType,
                takenMillis = taken,
                thumbId = f.info["thumb_id"]?.ifEmpty { null },
            )
        }.sortedByDescending { it.takenMillis }

    fun remoteNameFor(m: LocalMedia): String =
        settings.remoteNameOverride(m.id) ?: run {
            val ym = SimpleDateFormat("yyyy/MM", Locale.US).format(Date(m.takenMillis))
            val safe = m.name.replace(Regex("[\\\\/\\p{Cntrl}]"), "_")
            "$PHOTOS$ym/${m.takenMillis}_$safe"
        }

    /** True when the exact same file (same name and size) is already in the cloud. */
    fun isBackedUp(m: LocalMedia, remoteByName: Map<String, RemotePhoto>): Boolean {
        val remote = remoteByName[remoteNameFor(m)] ?: return false
        return remote.size == m.size || settings.uploadedSize(m.id) == m.size
    }

    private fun readUri(m: LocalMedia): Uri {
        // With ACCESS_MEDIA_LOCATION, ask for the original so GPS location in the photo is kept.
        val granted = context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return if (granted && !m.isVideo) MediaStore.setRequireOriginal(m.uri) else m.uri
    }

    private fun open(m: LocalMedia): InputStream =
        context.contentResolver.openInputStream(readUri(m)) ?: error("Cannot open ${m.name}")

    suspend fun upload(m: LocalMedia): RemotePhoto = withContext(Dispatchers.IO) {
        val name = remoteNameFor(m)

        // 1) Thumbnail (optional; failure is not fatal).
        val thumbId = try {
            val bmp = context.contentResolver.loadThumbnail(m.uri, Size(480, 480), null)
            val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            b2.upload(thumbNameFor(name), "image/jpeg", bytes.size.toLong(), sha1(bytes.inputStream()), emptyMap()) {
                bytes.inputStream()
            }.fileId
        } catch (e: Exception) {
            if (e is B2Exception && e.status == 401) throw e
            null
        }

        // 2) Original file. Size is measured from the stream (MediaStore's SIZE can be stale).
        var length = 0L
        val hash = open(m).use { input ->
            val md = MessageDigest.getInstance("SHA-1")
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                md.update(buf, 0, n); length += n
            }
            md.digest().toHex()
        }
        val info = buildMap {
            put("src_last_modified_millis", m.takenMillis.toString())
            if (thumbId != null) put("thumb_id", thumbId)
        }
        val f = b2.upload(name, m.mime, length, hash, info) { open(m) }
        settings.recordUpload(m.id, m.size)
        RemotePhoto(f.fileId, f.fileName, m.name, f.size, m.mime, m.takenMillis, thumbId)
            .also { _uploads.tryEmit(it) }
    }

    suspend fun delete(p: RemotePhoto) {
        b2.delete(p.fileName, p.fileId)
        if (p.thumbId != null) runCatching { b2.delete(p.thumbName, p.thumbId) }
    }

    suspend fun shareLink(p: RemotePhoto) = b2.shareLink(p.fileName)

    /** Saves a cloud photo into the phone's Pictures/Cloud Photos (or Movies/Cloud Photos) folder. */
    suspend fun downloadToPhone(p: RemotePhoto): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = if (p.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val dir = if (p.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, p.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, p.contentType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Cloud Photos")
            put(MediaStore.MediaColumns.DATE_TAKEN, p.takenMillis)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("Could not create file on phone")
        try {
            b2.download(p.fileName) { input ->
                resolver.openOutputStream(uri)!!.use { out -> input.copyTo(out) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // Remember it is the same file as the cloud copy, so it is not uploaded again.
            settings.setRemoteNameOverride(android.content.ContentUris.parseId(uri), p.fileName)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Downloads into the app cache so it can be shared to other apps as a real file. */
    suspend fun downloadForSharing(p: RemotePhoto): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, p.displayName)
        if (file.exists() && file.length() == p.size) return@withContext file
        b2.download(p.fileName) { input -> file.outputStream().use { input.copyTo(it) } }
        file
    }

    // ---- albums ----

    /** Reads albums from the bucket (none yet is fine). */
    suspend fun loadAlbums(): List<Album> = withContext(Dispatchers.IO) {
        try {
            var text = ""
            b2.download(AlbumsJson.FILE) { input -> text = input.readBytes().decodeToString() }
            AlbumsJson.parse(text)
        } catch (e: B2Exception) {
            if (e.status == 404) emptyList() else throw e
        }
    }

    suspend fun saveAlbums(albums: List<Album>) {
        val bytes = AlbumsJson.write(albums).toByteArray()
        b2.upload(AlbumsJson.FILE, "application/json", bytes.size.toLong(), sha1(bytes.inputStream()), emptyMap()) {
            bytes.inputStream()
        }
    }

    fun clearShareCache() {
        File(context.cacheDir, "shared").listFiles()?.forEach { it.delete() }
    }

    companion object {
        const val PHOTOS = "photos/"
        const val THUMBS = "thumbs/"
        fun thumbNameFor(fileName: String) = THUMBS + fileName.removePrefix(PHOTOS) + ".jpg"

        private fun sha1(input: InputStream): String = input.use {
            val md = MessageDigest.getInstance("SHA-1")
            md.update(it.readBytes()); md.digest().toHex()
        }

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}

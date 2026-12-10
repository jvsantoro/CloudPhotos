package com.cloudphotos.app.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** A photo or video on the phone. */
data class LocalMedia(
    val id: Long,
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String,
    val takenMillis: Long,
    val isVideo: Boolean,
)

object LocalMediaSource {
    fun query(context: Context): List<LocalMedia> {
        val out = ArrayList<LocalMedia>()
        out += queryCollection(context, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), false)
        out += queryCollection(context, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true)
        out.sortByDescending { it.takenMillis }
        return out
    }

    private fun queryCollection(context: Context, collection: Uri, video: Boolean): List<LocalMedia> {
        val cols = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        val out = ArrayList<LocalMedia>()
        context.contentResolver.query(
            collection, cols, "${MediaStore.MediaColumns.SIZE} > 0", null, null
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(cols[0])
            val iName = c.getColumnIndexOrThrow(cols[1])
            val iSize = c.getColumnIndexOrThrow(cols[2])
            val iMime = c.getColumnIndexOrThrow(cols[3])
            val iTaken = c.getColumnIndexOrThrow(cols[4])
            val iAdded = c.getColumnIndexOrThrow(cols[5])
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val taken = if (c.isNull(iTaken) || c.getLong(iTaken) <= 0) c.getLong(iAdded) * 1000 else c.getLong(iTaken)
                out += LocalMedia(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = c.getString(iName) ?: "file_$id",
                    size = c.getLong(iSize),
                    mime = c.getString(iMime) ?: if (video) "video/mp4" else "image/jpeg",
                    takenMillis = taken,
                    isVideo = video,
                )
            }
        }
        return out
    }
}

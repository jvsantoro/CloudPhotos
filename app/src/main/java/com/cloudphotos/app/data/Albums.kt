package com.cloudphotos.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * An album is a named list of cloud photos. Photos are referenced by their cloud file name,
 * never copied, so albums take no extra storage and a photo can be in several albums.
 */
data class Album(val id: String, val name: String, val created: Long, val files: List<String>)

/** Albums are stored in the bucket as albums/albums.json, so they survive reinstalls. */
object AlbumsJson {
    const val FILE = "albums/albums.json"

    fun parse(text: String): List<Album> {
        if (text.isBlank()) return emptyList()
        val arr = JSONObject(text).optJSONArray("albums") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            val files = a.optJSONArray("files") ?: JSONArray()
            Album(
                id = a.getString("id"),
                name = a.optString("name", "Album"),
                created = a.optLong("created"),
                files = (0 until files.length()).map { files.getString(it) },
            )
        }
    }

    fun write(albums: List<Album>): String {
        val arr = JSONArray()
        for (a in albums) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("created", a.created)
                    .put("files", JSONArray(a.files))
            )
        }
        return JSONObject().put("version", 1).put("albums", arr).toString()
    }
}

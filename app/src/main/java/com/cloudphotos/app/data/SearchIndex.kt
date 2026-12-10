package com.cloudphotos.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * Words found in each cloud photo (what's in it, and any text in it), kept on the phone.
 * Key: the cloud file name. Value: lower-case words.
 */
class SearchIndex(context: Context) {
    private val file = File(context.filesDir, "search_index.json")
    private val entries = HashMap<String, String>()
    private var unsaved = 0

    /** Number of indexed photos; changes whenever the index does, so screens can refresh. */
    private val _count = MutableStateFlow(0)
    val count = _count.asStateFlow()

    init {
        runCatching {
            if (file.exists()) {
                val j = JSONObject(file.readText())
                j.keys().forEach { k -> entries[k] = j.optString(k) }
            }
        }
        _count.value = entries.size
    }

    @Synchronized fun has(fileName: String) = entries.containsKey(fileName)
    @Synchronized fun get(fileName: String): String? = entries[fileName]

    @Synchronized fun put(fileName: String, words: String) {
        entries[fileName] = words
        _count.value = entries.size
        if (++unsaved >= 20) save()
    }

    @Synchronized fun remove(fileName: String) {
        if (entries.remove(fileName) != null) { _count.value = entries.size; save() }
    }

    @Synchronized fun save() {
        unsaved = 0
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(JSONObject(entries as Map<*, *>).toString())
            tmp.renameTo(file)
        }
    }
}

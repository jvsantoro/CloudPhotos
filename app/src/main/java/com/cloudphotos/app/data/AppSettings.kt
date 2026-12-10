package com.cloudphotos.app.data

import android.content.Context

data class B2Credentials(val keyId: String, val appKey: String, val bucketName: String)

/** Stored in the app's private storage, which other apps cannot read. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun credentials(): B2Credentials? {
        val id = prefs.getString("keyId", null) ?: return null
        val key = prefs.getString("appKey", null) ?: return null
        return B2Credentials(id, key, prefs.getString("bucket", "") ?: "")
    }

    fun saveCredentials(c: B2Credentials) {
        prefs.edit().putString("keyId", c.keyId.trim()).putString("appKey", c.appKey.trim())
            .putString("bucket", c.bucketName.trim()).apply()
    }

    fun clearCredentials() {
        prefs.edit().remove("keyId").remove("appKey").remove("bucket").apply()
    }

    var autoBackup: Boolean
        get() = prefs.getBoolean("autoBackup", false)
        set(v) { prefs.edit().putBoolean("autoBackup", v).apply() }

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifiOnly", true)
        set(v) { prefs.edit().putBoolean("wifiOnly", v).apply() }

    /** Phone items that were downloaded from the cloud map to their existing cloud name. */
    fun remoteNameOverride(mediaId: Long): String? = prefs.getString("dl_$mediaId", null)
    fun setRemoteNameOverride(mediaId: Long, name: String) { prefs.edit().putString("dl_$mediaId", name).apply() }

    /** Phone file size recorded when an item was uploaded, or -1. */
    fun uploadedSize(mediaId: Long): Long = prefs.getLong("up_$mediaId", -1)
    fun recordUpload(mediaId: Long, size: Long) { prefs.edit().putLong("up_$mediaId", size).apply() }
}

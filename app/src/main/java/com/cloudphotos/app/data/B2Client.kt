package com.cloudphotos.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder

/** Error returned by Backblaze B2. [status] is the HTTP status code. */
class B2Exception(val status: Int, val code: String, message: String) : IOException(message)

/** A file stored in the B2 bucket (as returned by b2_list_file_names). */
data class B2File(
    val fileId: String,
    val fileName: String,
    val size: Long,
    val contentType: String,
    val uploadTimestamp: Long,
    val info: Map<String, String>,
)

/**
 * Minimal client for the Backblaze B2 native API (v2).
 * Docs: https://www.backblaze.com/apidocs/introduction-to-the-b2-native-api
 */
class B2Client(private val http: OkHttpClient, private val settings: AppSettings) {

    data class Session(
        val accountId: String,
        val apiUrl: String,
        val downloadUrl: String,
        val token: String,
        val bucketId: String,
        val bucketName: String,
        val createdAt: Long,
    )

    private val json = "application/json; charset=utf-8".toMediaType()
    private val mutex = Mutex()
    @Volatile private var session: Session? = null

    fun reset() { session = null }

    /** Returns a valid session, authorizing if needed (tokens last 24h; we refresh at 20h). */
    suspend fun session(force: Boolean = false): Session = mutex.withLock {
        val s = session
        if (!force && s != null && System.currentTimeMillis() - s.createdAt < 20 * 3600_000L) return s
        withContext(Dispatchers.IO) { authorize() }.also { session = it }
    }

    private fun authorize(): Session {
        val creds = settings.credentials() ?: throw B2Exception(0, "not_configured", "Cloud storage is not set up yet")
        val req = Request.Builder()
            .url("https://api.backblazeb2.com/b2api/v2/b2_authorize_account")
            .header("Authorization", Credentials.basic(creds.keyId.trim(), creds.appKey.trim()))
            .build()
        val res = execJson(req)
        val accountId = res.getString("accountId")
        val apiUrl = res.getString("apiUrl")
        val downloadUrl = res.getString("downloadUrl")
        val token = res.getString("authorizationToken")
        val allowed = res.optJSONObject("allowed")
        val allowedId = allowed?.str("bucketId")
        val allowedName = allowed?.str("bucketName")
        val wanted = creds.bucketName.trim()

        val (bucketId, bucketName) = when {
            allowedId != null && allowedName != null && (wanted.isEmpty() || wanted == allowedName) ->
                allowedId to allowedName
            wanted.isEmpty() -> throw B2Exception(0, "no_bucket", "Enter your bucket name")
            else -> {
                val body = JSONObject().put("accountId", accountId).put("bucketName", wanted)
                val list = execJson(post("$apiUrl/b2api/v2/b2_list_buckets", token, body))
                val buckets = list.getJSONArray("buckets")
                if (buckets.length() == 0) throw B2Exception(0, "no_bucket", "Bucket \"$wanted\" not found")
                buckets.getJSONObject(0).getString("bucketId") to wanted
            }
        }
        return Session(accountId, apiUrl, downloadUrl, token, bucketId, bucketName, System.currentTimeMillis())
    }

    /** Runs [block] with a session; re-authorizes once if the token expired. */
    private suspend fun <T> withAuth(block: (Session) -> T): T {
        val s = session()
        return try {
            withContext(Dispatchers.IO) { block(s) }
        } catch (e: B2Exception) {
            if (e.status != 401) throw e
            val fresh = session(force = true)
            withContext(Dispatchers.IO) { block(fresh) }
        }
    }

    /** Lists every file under [prefix]. */
    suspend fun listAll(prefix: String): List<B2File> = withAuth { s ->
        val out = ArrayList<B2File>()
        var start: String? = null
        do {
            val body = JSONObject()
                .put("bucketId", s.bucketId)
                .put("prefix", prefix)
                .put("maxFileCount", 1000)
            if (start != null) body.put("startFileName", start)
            val res = execJson(post("${s.apiUrl}/b2api/v2/b2_list_file_names", s.token, body))
            val files = res.getJSONArray("files")
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                if (f.optString("action") != "upload") continue
                val infoJson = f.optJSONObject("fileInfo")
                val info = HashMap<String, String>()
                infoJson?.keys()?.forEach { k -> info[k] = infoJson.optString(k) }
                out += B2File(
                    fileId = f.getString("fileId"),
                    fileName = f.getString("fileName"),
                    size = f.optLong("contentLength"),
                    contentType = f.optString("contentType"),
                    uploadTimestamp = f.optLong("uploadTimestamp"),
                    info = info,
                )
            }
            start = res.str("nextFileName")
        } while (start != null)
        out
    }

    /**
     * Uploads one file. [open] must return a fresh stream of the content each time it is
     * called (it may be called again if the upload is retried).
     */
    suspend fun upload(
        fileName: String,
        contentType: String,
        length: Long,
        sha1: String,
        info: Map<String, String>,
        open: () -> InputStream,
    ): B2File {
        var lastError: IOException? = null
        repeat(3) { attempt ->
            try {
                return withAuth { s ->
                    val urlRes = execJson(
                        post("${s.apiUrl}/b2api/v2/b2_get_upload_url", s.token, JSONObject().put("bucketId", s.bucketId))
                    )
                    val body = StreamBody(contentType.toMediaType(), length, open)
                    val req = Request.Builder()
                        .url(urlRes.getString("uploadUrl"))
                        .header("Authorization", urlRes.getString("authorizationToken"))
                        .header("X-Bz-File-Name", encodePath(fileName))
                        .header("X-Bz-Content-Sha1", sha1)
                        .apply { info.forEach { (k, v) -> header("X-Bz-Info-$k", encodePath(v)) } }
                        .post(body)
                        .build()
                    val f = execJson(req)
                    B2File(
                        fileId = f.getString("fileId"),
                        fileName = f.getString("fileName"),
                        size = f.optLong("contentLength"),
                        contentType = f.optString("contentType"),
                        uploadTimestamp = f.optLong("uploadTimestamp"),
                        info = info,
                    )
                }
            } catch (e: IOException) {
                // 400-level errors other than auth / rate limiting will not get better on retry.
                if (e is B2Exception && e.status in 400..499 && e.status != 401 && e.status != 408 && e.status != 429) throw e
                lastError = e
                delay(1000L * (attempt + 1))
            }
        }
        throw lastError ?: IOException("Upload failed")
    }

    suspend fun delete(fileName: String, fileId: String) {
        withAuth { s ->
            val body = JSONObject().put("fileName", fileName).put("fileId", fileId)
            try {
                execJson(post("${s.apiUrl}/b2api/v2/b2_delete_file_version", s.token, body))
            } catch (e: B2Exception) {
                if (e.code != "file_not_present") throw e
            }
        }
    }

    /** A public link to [fileName] that works for [seconds] (B2 allows up to 7 days). */
    suspend fun shareLink(fileName: String, seconds: Int = 7 * 24 * 3600): String = withAuth { s ->
        val body = JSONObject()
            .put("bucketId", s.bucketId)
            .put("fileNamePrefix", fileName)
            .put("validDurationInSeconds", seconds)
        val res = execJson(post("${s.apiUrl}/b2api/v2/b2_get_download_authorization", s.token, body))
        fileUrl(s, fileName) + "?Authorization=" + URLEncoder.encode(res.getString("authorizationToken"), "UTF-8")
    }

    fun fileUrl(s: Session, fileName: String) = "${s.downloadUrl}/file/${encodePath(s.bucketName)}/${encodePath(fileName)}"

    /** Streams a file's bytes to [consume]. */
    suspend fun download(fileName: String, consume: (InputStream) -> Unit) {
        withAuth { s ->
            val req = Request.Builder().url(fileUrl(s, fileName)).header("Authorization", s.token).build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw errorFrom(res.code, res.body?.string())
                consume(res.body!!.byteStream())
            }
        }
    }

    // ---- helpers ----

    private fun post(url: String, token: String, body: JSONObject) = Request.Builder()
        .url(url)
        .header("Authorization", token)
        .post(body.toString().toRequestBody(json))
        .build()

    private fun execJson(req: Request): JSONObject =
        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw errorFrom(res.code, text)
            JSONObject(text)
        }

    private fun errorFrom(status: Int, text: String?): B2Exception = try {
        val j = JSONObject(text ?: "")
        B2Exception(status, j.optString("code"), j.optString("message").ifEmpty { "Error $status" })
    } catch (_: Exception) {
        B2Exception(status, "http_$status", "Cloud storage error $status")
    }

    private fun JSONObject.str(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).ifEmpty { null }

    private class StreamBody(
        private val type: MediaType,
        private val length: Long,
        private val open: () -> InputStream,
    ) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = length
        override fun writeTo(sink: BufferedSink) {
            open().source().use { sink.writeAll(it) }
        }
    }

    companion object {
        /** Percent-encodes a B2 file name, keeping '/' as-is. */
        fun encodePath(name: String): String =
            URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("%2F", "/")
    }
}

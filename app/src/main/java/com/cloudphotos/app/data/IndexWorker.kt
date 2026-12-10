package com.cloudphotos.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Size
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cloudphotos.app.CloudPhotosApp
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import kotlin.math.max

/**
 * Makes cloud photos searchable: on the phone (nothing is sent anywhere), ML Kit lists what is in
 * each photo ("dog", "Christmas tree", "beach"…) and reads any text in it. Uses the copy still on
 * the phone when there is one; otherwise downloads it, so this only runs on Wi-Fi.
 * Safe to stop at any time: it picks up where it left off.
 */
class IndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as CloudPhotosApp
        val repo = app.repository
        val index = app.searchIndex
        if (repo.settings.credentials() == null) return Result.success()

        val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build())
        val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val tmp = File(applicationContext.cacheDir, "index-tmp")
        return try {
            val remote = repo.listRemote()
            val todo = remote.filter { !index.has(it.fileName) }
            if (todo.isEmpty()) return Result.success()
            // Cloud name -> photo still on this phone, so it needn't be downloaded.
            val onPhone = runCatching { LocalMediaSource.query(applicationContext) }.getOrDefault(emptyList())
                .associateBy { repo.remoteNameFor(it) }

            for (p in todo) {
                if (isStopped) return Result.retry()
                val bitmap = try {
                    loadBitmap(repo, p, onPhone[p.fileName], tmp)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    throw e                                       // network problem: retry later
                } catch (e: Exception) {
                    null                                          // unreadable file: index the name only
                }
                val words = StringBuilder(p.displayName.substringBeforeLast('.').replace('_', ' '))
                if (bitmap != null) {
                    val image = InputImage.fromBitmap(bitmap, 0)
                    runCatching { Tasks.await(labeler.process(image)).forEach { words.append(' ').append(it.text) } }
                    runCatching { words.append(' ').append(Tasks.await(ocr.process(image)).text) }
                    bitmap.recycle()
                }
                index.put(p.fileName, words.toString().lowercase().replace(Regex("\\s+"), " ").trim())
            }
            Result.success()
        } catch (e: B2Exception) {
            if (e.status == 401 || e.status == 403) Result.failure() else Result.retry()
        } catch (e: IOException) {
            Result.retry()
        } finally {
            index.save()
            labeler.close()
            ocr.close()
            tmp.delete()
        }
    }

    /** A decoded image about 1600 px on its longest side (enough to read text), or a video's preview. */
    private suspend fun loadBitmap(repo: PhotoRepository, p: RemotePhoto, local: LocalMedia?, tmp: File): Bitmap? {
        val resolver = applicationContext.contentResolver
        if (p.isVideo) {
            if (local != null) return resolver.loadThumbnail(local.uri, Size(640, 640), null).softwareCopy()
            if (p.thumbId == null) return null
            repo.b2.download(p.thumbName) { input -> tmp.outputStream().use { input.copyTo(it) } }
            return decode(ImageDecoder.createSource(tmp))
        }
        if (local != null) return decode(ImageDecoder.createSource(resolver, local.uri))
        repo.b2.download(p.fileName) { input -> tmp.outputStream().use { input.copyTo(it) } }
        return decode(ImageDecoder.createSource(tmp))
    }

    private fun decode(source: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE        // ML Kit needs a readable bitmap
            val longest = max(info.size.width, info.size.height)
            if (longest > 1600) {
                val scale = 1600f / longest
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        }

    private fun Bitmap.softwareCopy(): Bitmap =
        if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this

    companion object {
        private const val NAME = "search-index"

        /** [afterCurrent]: queue another pass after one already running (e.g. new uploads). */
        fun enqueue(context: Context, afterCurrent: Boolean = false) {
            val req = OneTimeWorkRequestBuilder<IndexWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)    // Wi-Fi only
                        .setRequiresBatteryNotLow(true)
                        .build()
                ).build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, if (afterCurrent) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, req
            )
        }
    }
}

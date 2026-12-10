package com.cloudphotos.app.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cloudphotos.app.CloudPhotosApp
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Uploads every phone photo/video that is not in the cloud yet (or only the ids given). */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as CloudPhotosApp).repository
        if (repo.settings.credentials() == null) return Result.failure()
        val onlyIds = inputData.getLongArray(KEY_IDS)?.toSet()
        return try {
            val remote = repo.listRemote().associateBy { it.fileName }
            val pending = LocalMediaSource.query(applicationContext)
                .filter { onlyIds == null || it.id in onlyIds }
                .filter { !repo.isBackedUp(it, remote) }
            var done = 0
            var failed = 0
            setProgress(workDataOf(KEY_DONE to 0, KEY_TOTAL to pending.size))
            for (m in pending) {
                if (isStopped) return Result.retry()   // e.g. lost Wi-Fi; WorkManager resumes later
                try {
                    repo.upload(m)
                } catch (e: B2Exception) {
                    if (e.status == 401 || e.status == 403 || e.code == "not_configured") throw e
                    failed++
                } catch (e: java.io.FileNotFoundException) {
                    failed++                            // file was removed from the phone
                } catch (e: SecurityException) {
                    failed++                            // file no longer readable
                } catch (e: IllegalStateException) {
                    failed++
                }
                done++
                setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to pending.size))
            }
            Result.success(workDataOf(KEY_DONE to done - failed, KEY_FAILED to failed))
        } catch (e: B2Exception) {
            if (e.status in 500..599 || e.status == 429) Result.retry()
            else Result.failure(workDataOf(KEY_ERROR to e.message))
        } catch (e: IOException) {
            Result.retry()                              // network problem: try again later
        }
    }

    companion object {
        const val KEY_IDS = "ids"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_FAILED = "failed"
        const val KEY_ERROR = "error"
        const val MANUAL = "manual-backup"
        const val AUTO = "auto-backup"

        fun runNow(context: Context, ids: LongArray? = null) {
            val req = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .apply { if (ids != null) setInputData(Data.Builder().putLongArray(KEY_IDS, ids).build()) }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(MANUAL, ExistingWorkPolicy.KEEP, req)
        }

        fun schedule(context: Context, enabled: Boolean, wifiOnly: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) { wm.cancelUniqueWork(AUTO); return }
            val req = PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                ).build()
            wm.enqueueUniquePeriodicWork(AUTO, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

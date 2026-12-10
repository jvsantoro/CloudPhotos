package com.cloudphotos.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cloudphotos.app.CloudPhotosApp
import com.cloudphotos.app.MainActivity
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Uploads every phone photo/video that is not in the cloud yet (or only the ids given).
 *
 * Runs as a foreground service with a progress notification, so Android keeps it going
 * while you use other apps or the screen is off (ordinary background work is paused
 * by Android after about 10 minutes).
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var lastNotified = 0L

    private fun buildNotification(done: Int, total: Int, failed: Int): android.app.Notification {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Photo backup", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = when {
            total == 0 -> "Checking what needs backing up…"
            failed > 0 -> "$done of $total · $failed couldn't be uploaded"
            else -> "$done of $total"
        }
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Backing up photos")
            .setContentText(text)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(
                android.R.drawable.ic_media_pause, "Pause",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
            )
            .build()
    }

    private fun foregroundInfo(done: Int, total: Int, failed: Int) =
        ForegroundInfo(NOTIFICATION_ID, buildNotification(done, total, failed), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    override suspend fun getForegroundInfo() = foregroundInfo(0, 0, 0)

    /** Becomes a foreground service; returns null on success, else Android's reason for refusing.
     *  If refused, the backup carries on as ordinary background work. */
    private suspend fun goForeground(): String? = try {
        setForeground(foregroundInfo(0, 0, 0)); null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "${e.javaClass.simpleName}: ${e.message ?: "no details"}".take(300)
    }

    private fun updateNotification(done: Int, total: Int, failed: Int, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotified < 1000) return
        lastNotified = now
        runCatching { notifications.notify(NOTIFICATION_ID, buildNotification(done, total, failed)) }
    }

    override suspend fun doWork(): Result {
        val repo = (applicationContext as CloudPhotosApp).repository
        if (repo.settings.credentials() == null) return Result.failure()
        val onlyIds = inputData.getLongArray(KEY_IDS)?.toSet()
        val fgError = goForeground()
        val foreground = fgError == null
        fun progress(done: Int, total: Int, failed: Int) = Data.Builder()
            .putInt(KEY_DONE, done).putInt(KEY_TOTAL, total).putInt(KEY_FAILED, failed)
            .putBoolean(KEY_FOREGROUND, foreground).putString(KEY_FG_ERROR, fgError)
            .build()
        return try {
            val remote = repo.listRemote().associateBy { it.fileName }
            val pending = LocalMediaSource.query(applicationContext)
                .filter { onlyIds == null || it.id in onlyIds }
                .filter { !repo.isBackedUp(it, remote) }
            var done = 0
            var failed = 0
            setProgress(progress(0, pending.size, 0))
            if (foreground) updateNotification(0, pending.size, 0, force = true)
            for (m in pending) {
                if (isStopped) return Result.retry()   // e.g. lost Wi-Fi; resumes automatically, skipping what's done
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
                setProgress(progress(done, pending.size, failed))
                if (foreground) updateNotification(done, pending.size, failed)
            }
            if (done > failed) IndexWorker.enqueue(applicationContext, afterCurrent = true)   // make new photos searchable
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
        const val KEY_FOREGROUND = "foreground"
        const val KEY_FG_ERROR = "fgError"
        const val MANUAL = "manual-backup"
        const val AUTO = "auto-backup"
        private const val CHANNEL = "backup"
        private const val NOTIFICATION_ID = 1001

        fun runNow(context: Context, ids: LongArray? = null) {
            val req = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .apply { if (ids != null) setInputData(Data.Builder().putLongArray(KEY_IDS, ids).build()) }
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)   // resume quickly after a pause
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

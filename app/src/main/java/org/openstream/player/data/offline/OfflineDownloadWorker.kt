package org.openstream.player.data.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.openstream.player.OpenStreamApplication
import org.openstream.player.R

class OfflineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as OpenStreamApplication).container
        val dao = container.database.offlineDownloadDao()
        val downloader = container.offlineDownloader

        ensureChannel()
        setForeground(createForegroundInfo("Подготовка загрузок...", 0, 0))

        while (!isStopped) {
            val next = dao.nextPending() ?: break
            setForeground(createForegroundInfo(next.title, 0, 100))
            downloader.executeTask(next) { done, total ->
                val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                setForegroundAsync(createForegroundInfo(next.title, pct, 100))
            }
        }
        return Result.success()
    }

    private fun ensureChannel() {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = applicationContext.getString(R.string.download_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(title: String, progress: Int, max: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (max > 0) "Загрузка: $progress%" else "Загрузка...")
            .setOngoing(true)
            .setProgress(max, progress, max == 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val WORK_NAME = "openstream_offline_downloads"
        private const val CHANNEL_ID = "openstream_downloads"
        private const val NOTIFICATION_ID = 7301

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<OfflineDownloadWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}

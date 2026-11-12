package com.hyypucs.y2sync.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object WorkScheduler {

    private const val DOWNLOAD_PERIODIC_WORK_NAME = "y2sync_download_periodic"
    private const val CLEANUP_PERIODIC_WORK_NAME = "y2sync_cleanup_periodic"

    fun schedulePeriodicWork(context: Context) {
        val workManager = WorkManager.getInstance(context)

        // 1. 다운로드 정기 워커 (1시간 주기)
        val downloadConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val downloadRequest = PeriodicWorkRequestBuilder<DownloadWorker>(1, TimeUnit.HOURS)
            .setConstraints(downloadConstraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            DOWNLOAD_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            downloadRequest
        )

        // 2. 자동 삭제 클린업 워커 (30분 주기)
        val cleanupRequest = PeriodicWorkRequestBuilder<CleanupWorker>(30, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            CLEANUP_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            cleanupRequest
        )
    }

    fun triggerImmediateDownload(context: Context) {
        val downloadRequest = OneTimeWorkRequestBuilder<DownloadWorker>().build()
        WorkManager.getInstance(context).enqueue(downloadRequest)
    }

    fun triggerImmediateCleanup(context: Context) {
        val cleanupRequest = OneTimeWorkRequestBuilder<CleanupWorker>().build()
        WorkManager.getInstance(context).enqueue(cleanupRequest)
    }
}

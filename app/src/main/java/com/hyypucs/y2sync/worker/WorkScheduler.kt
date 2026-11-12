package com.hyypucs.y2sync.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object WorkScheduler {

    private const val DOWNLOAD_PERIODIC_WORK_NAME = "y2sync_download_periodic"
    private const val CLEANUP_PERIODIC_WORK_NAME = "y2sync_cleanup_periodic"
    private const val DOWNLOAD_IMMEDIATE_WORK_NAME = "y2sync_download_immediate"

    fun schedulePeriodicWork(context: Context, minScanIntervalMinutes: Long = 15) {
        val workManager = WorkManager.getInstance(context)

        // 1. 다운로드 및 신규 파일 모니터링 정기 워커 (최소 15분 주기, WorkManager 제약 준수)
        val downloadConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val interval = maxOf(15L, minScanIntervalMinutes)
        val downloadRequest = PeriodicWorkRequestBuilder<DownloadWorker>(interval, TimeUnit.MINUTES)
            .setConstraints(downloadConstraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            DOWNLOAD_PERIODIC_WORK_NAME,
            // 앱 실행·부팅 때마다 호출되는데 UPDATE는 다음 실행 타이머를 매번 초기화해
            // 정기 동기화가 계속 밀린다. 이미 등록돼 있으면 유지한다.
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

    /**
     * Wi-Fi 전용 잡들의 안전한 다운로드를 위해 UNMETERED 제약조건 기반 즉시 다운로드를 큐잉하거나,
     * Wi-Fi 복구 시 즉각 이어서 다운로드하도록 트리거합니다.
     */
    fun triggerImmediateDownload(context: Context, wifiOnly: Boolean = false) {
        val constraints = Constraints.Builder().apply {
            if (wifiOnly) {
                setRequiredNetworkType(NetworkType.UNMETERED)
            } else {
                setRequiredNetworkType(NetworkType.CONNECTED)
            }
        }.build()

        val downloadRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            DOWNLOAD_IMMEDIATE_WORK_NAME,
            // Wi-Fi가 흔들릴 때 REPLACE는 실행 중인 다운로드를 강제 취소해 처음부터 다시 받게 한다.
            ExistingWorkPolicy.KEEP,
            downloadRequest
        )
    }

    fun cancelAllDownloads(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(DOWNLOAD_IMMEDIATE_WORK_NAME)
        workManager.cancelUniqueWork(DOWNLOAD_PERIODIC_WORK_NAME)
    }

    fun triggerImmediateCleanup(context: Context) {
        val cleanupRequest = OneTimeWorkRequestBuilder<CleanupWorker>().build()
        WorkManager.getInstance(context).enqueue(cleanupRequest)
    }
}

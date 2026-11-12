package com.hyypucs.y2sync.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltWorker
class CleanupWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SyncRepository,
    private val mediaStoreHelper: MediaStoreHelper,
    private val storageSafetyManager: StorageSafetyManager
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()

        // 1. 만료 시간 경과 파일 자동 삭제
        val expiredFiles = repository.getExpiredFiles(currentTime, limit = 100)
        for (file in expiredFiles) {
            if (isStopped) break
            deleteSingleFile(file.localFileUri, file.isMediaStore, file.id)
        }

        // 2. [비상 안전장치] 만약 기기 여유 공간이 1GB 미만으로 극도로 부족할 경우
        // 아직 만료시간이 되지 않은 미디어라도 오래된 순으로 긴급 정리하여 기기 다운 방지
        val freeSpaceMb = storageSafetyManager.getAvailableStorageMb()
        if (freeSpaceMb < StorageSafetyManager.DEFAULT_MIN_FREE_SPACE_MB) {
            val emergencyFiles = repository.getExpiredFiles(currentTime + (365L * 24 * 3600 * 1000), limit = 20)
            for (file in emergencyFiles) {
                if (isStopped) break
                if (storageSafetyManager.getAvailableStorageMb() >= StorageSafetyManager.DEFAULT_MIN_FREE_SPACE_MB) {
                    break
                }
                deleteSingleFile(file.localFileUri, file.isMediaStore, file.id)
            }
        }

        Result.success()
    }

    private suspend fun deleteSingleFile(uriString: String, isMediaStore: Boolean, fileId: Long) {
        try {
            val uri = Uri.parse(uriString)
            if (isMediaStore) {
                mediaStoreHelper.deleteMediaUri(uri)
            } else {
                val docFile = DocumentFile.fromSingleUri(appContext, uri)
                if (docFile != null && docFile.exists()) {
                    docFile.delete()
                }
            }
            repository.markFileAsDeleted(fileId)
        } catch (_: Exception) {
            repository.markFileAsDeleted(fileId)
        }
    }
}

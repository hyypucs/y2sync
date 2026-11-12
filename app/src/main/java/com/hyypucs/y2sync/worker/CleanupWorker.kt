package com.hyypucs.y2sync.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.repository.SyncRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltWorker
class CleanupWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SyncRepository,
    private val mediaStoreHelper: MediaStoreHelper
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        val expiredFiles = repository.getExpiredFiles(currentTime, limit = 100)

        for (file in expiredFiles) {
            if (isStopped) break

            try {
                val uri = Uri.parse(file.localFileUri)
                if (file.isMediaStore) {
                    mediaStoreHelper.deleteMediaUri(uri)
                } else {
                    val docFile = DocumentFile.fromSingleUri(appContext, uri)
                    if (docFile != null && docFile.exists()) {
                        docFile.delete()
                    }
                }
                repository.markFileAsDeleted(file.id)
            } catch (_: Exception) {
                // 이미 삭제되었거나 접근 불가능할 경우에도 삭제 플래그 갱신
                repository.markFileAsDeleted(file.id)
            }
        }

        Result.success()
    }
}

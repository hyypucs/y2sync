package com.hyypucs.y2sync.ui.joblist

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.dao.TodayTotalStats
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class JobListViewModel @Inject constructor(
    private val repository: SyncRepository
) : ViewModel() {

    val jobs: StateFlow<List<DownloadJobEntity>> = repository.getAllJobsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayTotalStats: StateFlow<TodayTotalStats?> = repository.getTodayTotalStatsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeDownloadingTasks: StateFlow<List<DownloadTaskEntity>> = repository.getActiveDownloadingTasksFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun getPendingTaskCountFlow(jobId: Long): kotlinx.coroutines.flow.Flow<Int> =
        repository.getPendingTaskCountFlow(jobId)

    fun getCompletedFileCountFlow(jobId: Long): kotlinx.coroutines.flow.Flow<Int> =
        repository.getCompletedFileCountFlow(jobId)

    fun getActiveDownloadingTaskForJobFlow(jobId: Long): kotlinx.coroutines.flow.Flow<DownloadTaskEntity?> =
        repository.getActiveDownloadingTaskForJobFlow(jobId)

    fun toggleJobActive(job: DownloadJobEntity) {
        viewModelScope.launch {
            repository.updateJobActiveStatus(job.id, !job.isActive)
        }
    }

    /**
     * 진행 중인 전체 동기화를 일시중지합니다.
     * WorkManager 워커를 취소하고, 실행 중인 태스크를 PAUSED 상태로 안전하게 보존합니다.
     */
    fun pauseAllDownloads(context: Context) {
        viewModelScope.launch {
            WorkScheduler.cancelAllDownloads(context)
            repository.markAllDownloadingAsPaused()
            repository.insertLog(0, "전체 동기화", "INFO", "", "사용자에 의해 전체 다운로드가 일시중지되었습니다.")
        }
    }

    /**
     * 특정 잡의 동기화를 일시중지합니다 (잡 토글을 끄고 워커 취소 후 남은 활성 잡 재스케줄링).
     */
    fun pauseJob(context: Context, job: DownloadJobEntity) {
        viewModelScope.launch {
            repository.updateJobActiveStatus(job.id, false)
            WorkScheduler.cancelAllDownloads(context)
            repository.markAllDownloadingAsPaused()
            repository.insertLog(job.id, job.title, "INFO", "", "사용자에 의해 '${job.title}' 잡이 일시중지되었습니다.")
            // 다른 활성 잡이 남아있다면 즉시 재개
            val activeList = repository.getActiveJobs()
            if (activeList.isNotEmpty()) {
                WorkScheduler.triggerImmediateDownload(context)
            }
        }
    }

    /**
     * 특정 잡의 대기 큐 및 진행 중 다운로드를 완전 취소합니다 (다운로드 대기 큐 비우기).
     */
    fun cancelJobDownloads(context: Context, job: DownloadJobEntity) {
        viewModelScope.launch {
            WorkScheduler.cancelAllDownloads(context)
            repository.deleteTasksByJob(job.id)
            repository.insertLog(job.id, job.title, "WARNING", "", "사용자에 의해 '${job.title}' 대기 큐 및 다운로드가 취소되었습니다.")
            val activeList = repository.getActiveJobs()
            if (activeList.isNotEmpty()) {
                WorkScheduler.triggerImmediateDownload(context)
            }
        }
    }

    /**
     * 전체 다운로드 취소: 워커 취소 및 모든 대기 태스크 제거
     */
    fun cancelAllDownloads(context: Context) {
        viewModelScope.launch {
            WorkScheduler.cancelAllDownloads(context)
            repository.deleteAllUnfinishedTasks()
            repository.insertLog(0, "전체 동기화", "WARNING", "", "사용자에 의해 전체 다운로드 큐가 취소/비워졌습니다.")
        }
    }

    fun deleteJob(job: DownloadJobEntity) {
        viewModelScope.launch {
            repository.deleteJob(job)
        }
    }
}

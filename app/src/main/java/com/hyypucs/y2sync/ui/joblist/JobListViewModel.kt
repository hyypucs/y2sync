package com.hyypucs.y2sync.ui.joblist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.dao.TodayTotalStats
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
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

    fun getPendingTaskCountFlow(jobId: Long): kotlinx.coroutines.flow.Flow<Int> =
        repository.getPendingTaskCountFlow(jobId)

    fun toggleJobActive(job: DownloadJobEntity) {
        viewModelScope.launch {
            repository.updateJobActiveStatus(job.id, !job.isActive)
        }
    }

    fun deleteJob(job: DownloadJobEntity) {
        viewModelScope.launch {
            repository.deleteJob(job)
        }
    }
}

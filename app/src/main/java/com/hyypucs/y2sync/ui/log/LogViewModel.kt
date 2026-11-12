package com.hyypucs.y2sync.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LogViewModel @Inject constructor(
    private val repository: SyncRepository
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow("ALL") // ALL, DOWNLOAD, DELETE, WARNING, ERROR
    val selectedFilter: StateFlow<String> = _selectedFilter.asStateFlow()

    val logs: StateFlow<List<SyncLogEntity>> = _selectedFilter.flatMapLatest { filter ->
        if (filter == "ALL") {
            repository.getRecentLogsFlow(limit = 300)
        } else {
            repository.getLogsByTypeFlow(filter, limit = 300)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalLogCount: StateFlow<Int> = repository.getTotalLogCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun setFilter(filter: String) {
        _selectedFilter.value = filter
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repository.clearAllLogs()
        }
    }

    fun deleteOldestLogs(count: Int = 100) {
        viewModelScope.launch {
            repository.deleteOldestLogs(count)
        }
    }

    fun redownload(log: SyncLogEntity) {
        if (log.remotePath.isBlank()) return
        viewModelScope.launch {
            repository.requestRedownload(log.jobId, log.remotePath, log.fileName)
            repository.insertLog(
                log.jobId,
                log.jobTitle,
                "INFO",
                log.fileName,
                "사용자가 로그에서 재다운로드를 요청하여 대기 큐에 재등록되었습니다.",
                remotePath = log.remotePath
            )
        }
    }
}

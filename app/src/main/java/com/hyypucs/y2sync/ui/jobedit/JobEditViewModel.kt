package com.hyypucs.y2sync.ui.jobedit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.FileTimeCondition
import com.hyypucs.y2sync.data.model.FileTimeMode
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.network.RemoteStorageManager
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class JobEditUiState(
    val title: String = "",
    val serverId: Long = 0L,
    val remotePath: String = "/",
    val localTreeUri: String = "",
    val saveToMediaStore: Boolean = true,
    val mediaStoreSubfolder: String = "y2sync",
    val preserveTimestamp: Boolean = true,
    val wifiDailyMaxCount: String = "1000",
    val allowCellular: Boolean = false,
    val cellularDailyMaxMb: String = "500",
    val cellularDailyMaxCount: String = "100",
    val minFreeStorageMb: String = "1024",
    val duplicateStrategy: String = "SKIP", // "SKIP" or "OVERWRITE"
    val autoDeleteHours: String = "48",
    val autoScanIntervalMinutes: String = "60",
    val timeWindows: List<String> = emptyList(), // "HH:mm-HH:mm" 리스트
    val fileTimeMode: FileTimeMode = FileTimeMode.ANY, // 파일 수정시간 조건 모드 (기본 ANY: 상관없음)
    val fileTimeFromMillis: Long? = null, // 조건 시작 (UTC epoch ms, 기기 로컬 시간으로 입력)
    val fileTimeToMillis: Long? = null, // 조건 종료 (UTC epoch ms, 기기 로컬 시간으로 입력)
    val serverName: String = "",
    val serverProtocol: String = "WEBDAV", // WEBDAV, SMB, FTP, SFTP
    val serverBaseUrl: String = "https://",
    val serverPort: String = "0",
    val serverRootPath: String = "/",
    val serverUsername: String = "",
    val serverPassword: String = "",
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null,
    val currentDeviceFreeMb: Long = 0L,
    val isSaved: Boolean = false,
    val showRemotePicker: Boolean = false,
    val showLocalPicker: Boolean = false
)

@HiltViewModel
class JobEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SyncRepository,
    val remoteStorageManager: RemoteStorageManager,
    private val storageSafetyManager: StorageSafetyManager
) : ViewModel() {

    private val jobId: Long = savedStateHandle.get<Long>("jobId") ?: -1L

    private val _uiState = MutableStateFlow(JobEditUiState())
    val uiState: StateFlow<JobEditUiState> = _uiState.asStateFlow()

    // 편집 시작 시점의 스냅샷 — 화면의 "변경됨" 판정(뒤로가기 경고) 기준.
    private val _initialState = MutableStateFlow<JobEditUiState?>(null)
    val initialState: StateFlow<JobEditUiState?> = _initialState.asStateFlow()

    val servers: StateFlow<List<WebDavServerEntity>> = repository.getAllServersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        val freeMb = storageSafetyManager.getAvailableStorageMb()
        _uiState.value = _uiState.value.copy(currentDeviceFreeMb = freeMb)

        if (jobId <= 0) {
            _initialState.value = _uiState.value
        }
        if (jobId > 0) {
            viewModelScope.launch {
                val job = repository.getJobById(jobId)
                if (job != null) {
                    val server = repository.getServerById(job.serverId)
                    val pwd = repository.getServerPassword(job.serverId).orEmpty()
                    val fileTimeCondition = FileTimeCondition.parse(job.fileTimeCondition)
                    _uiState.value = _uiState.value.copy(
                        title = job.title,
                        serverId = job.serverId,
                        remotePath = job.remotePath,
                        localTreeUri = job.localTreeUri,
                        saveToMediaStore = job.saveToMediaStore,
                        mediaStoreSubfolder = job.mediaStoreSubfolder,
                        preserveTimestamp = job.preserveTimestamp,
                        wifiDailyMaxCount = job.wifiDailyMaxCount.toString(),
                        allowCellular = job.allowCellular,
                        cellularDailyMaxMb = job.cellularDailyMaxMb.toString(),
                        cellularDailyMaxCount = job.cellularDailyMaxCount.toString(),
                        minFreeStorageMb = job.minFreeStorageMb.toString(),
                        duplicateStrategy = job.duplicateStrategy,
                        autoDeleteHours = job.autoDeleteHours.toString(),
                        autoScanIntervalMinutes = job.autoScanIntervalMinutes.toString(),
                        timeWindows = if (job.executionTimeWindows.isBlank()) emptyList() else job.executionTimeWindows.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        fileTimeMode = fileTimeCondition.mode,
                        fileTimeFromMillis = fileTimeCondition.fromMillis,
                        fileTimeToMillis = fileTimeCondition.toMillis,
                        serverName = server?.name.orEmpty(),
                        serverProtocol = server?.protocol ?: "WEBDAV",
                        serverBaseUrl = server?.baseUrl ?: "https://",
                        serverPort = server?.port?.toString() ?: "0",
                        serverRootPath = server?.rootPath ?: "/",
                        serverUsername = server?.username.orEmpty(),
                        serverPassword = pwd
                    )
                }
                _initialState.value = _uiState.value
            }
        }
    }

    fun onTitleChange(v: String) { _uiState.value = _uiState.value.copy(title = v) }
    fun onRemotePathChange(v: String) { _uiState.value = _uiState.value.copy(remotePath = v) }
    fun onLocalTreeUriChange(v: String) { _uiState.value = _uiState.value.copy(localTreeUri = v) }
    fun onSaveToMediaStoreChange(v: Boolean) { _uiState.value = _uiState.value.copy(saveToMediaStore = v) }
    fun onMediaStoreSubfolderChange(v: String) { _uiState.value = _uiState.value.copy(mediaStoreSubfolder = v) }
    fun onPreserveTimestampChange(v: Boolean) { _uiState.value = _uiState.value.copy(preserveTimestamp = v) }
    fun onWifiDailyMaxCountChange(v: String) { _uiState.value = _uiState.value.copy(wifiDailyMaxCount = v) }
    fun onAllowCellularChange(v: Boolean) { _uiState.value = _uiState.value.copy(allowCellular = v) }
    fun onCellularDailyMaxMbChange(v: String) { _uiState.value = _uiState.value.copy(cellularDailyMaxMb = v) }
    fun onCellularDailyMaxCountChange(v: String) { _uiState.value = _uiState.value.copy(cellularDailyMaxCount = v) }
    fun onMinFreeStorageMbChange(v: String) { _uiState.value = _uiState.value.copy(minFreeStorageMb = v) }
    fun onDuplicateStrategyChange(v: String) { _uiState.value = _uiState.value.copy(duplicateStrategy = v) }
    fun onAutoDeleteHoursChange(v: String) { _uiState.value = _uiState.value.copy(autoDeleteHours = v) }
    fun onAutoScanIntervalMinutesChange(v: String) { _uiState.value = _uiState.value.copy(autoScanIntervalMinutes = v) }

    fun onAddTimeWindow(windowStr: String = "00:00-06:00") {
        _uiState.value = _uiState.value.copy(timeWindows = _uiState.value.timeWindows + windowStr)
    }

    fun onUpdateTimeWindow(index: Int, windowStr: String) {
        val list = _uiState.value.timeWindows.toMutableList()
        if (index in list.indices) {
            list[index] = windowStr
            _uiState.value = _uiState.value.copy(timeWindows = list)
        }
    }

    fun onRemoveTimeWindow(index: Int) {
        val list = _uiState.value.timeWindows.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            _uiState.value = _uiState.value.copy(timeWindows = list)
        }
    }

    // 모드를 바꾸면 해당 모드에 필요한 경계가 비어 있을 때만 오늘 기준으로 채운다.
    // ANY로 돌아가도 경계 값은 지우지 않아 다시 모드를 바꾸면 이전 입력이 살아 있다.
    fun onFileTimeModeChange(mode: FileTimeMode) {
        val s = _uiState.value
        var from = s.fileTimeFromMillis
        var to = s.fileTimeToMillis
        if (mode == FileTimeMode.FROM || mode == FileTimeMode.BETWEEN) {
            if (from == null) from = startOfTodayMillis()
        }
        if (mode == FileTimeMode.TO || mode == FileTimeMode.BETWEEN) {
            if (to == null) to = endOfTodayMillis()
        }
        _uiState.value = s.copy(fileTimeMode = mode, fileTimeFromMillis = from, fileTimeToMillis = to)
    }

    fun onFileTimeFromChange(millis: Long) {
        _uiState.value = _uiState.value.copy(fileTimeFromMillis = millis)
    }

    fun onFileTimeToChange(millis: Long) {
        _uiState.value = _uiState.value.copy(fileTimeToMillis = millis)
    }

    private fun startOfTodayMillis(): Long {
        return java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun endOfTodayMillis(): Long {
        // 23:59:59.999 — "오늘까지"가 그날 마지막 파일까지 포함되도록 밀리초까지 채운다.
        return java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 23)
            set(java.util.Calendar.MINUTE, 59)
            set(java.util.Calendar.SECOND, 59)
            set(java.util.Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun onServerNameChange(v: String) { _uiState.value = _uiState.value.copy(serverName = v) }
    fun onServerProtocolChange(v: String) {
        val defaultUrl = when (v) {
            "SMB" -> "smb://"
            "FTP" -> "ftp://"
            "SFTP" -> "sftp://"
            else -> "https://"
        }
        val defaultPort = when (v) {
            "SMB" -> "445"
            "FTP" -> "21"
            "SFTP" -> "22"
            else -> "0"
        }
        val defaultRoot = when (v) {
            "SMB" -> "share"
            else -> "/"
        }
        // 사용자가 직접 입력한 값은 프로토콜을 바꿔도 유지한다 — 프리셋이거나
        // 비어 있을 때만 새 프로토콜 기본값으로 교체(잘못 눌렀다 돌아와도 입력 보존).
        val s = _uiState.value
        val urlPresets = setOf("", "https://", "http://", "smb://", "ftp://", "sftp://")
        val portPresets = setOf("", "0", "21", "22", "445")
        val rootPresets = setOf("", "/", "share")
        _uiState.value = s.copy(
            serverProtocol = v,
            serverBaseUrl = if (s.serverBaseUrl.trim() in urlPresets) defaultUrl else s.serverBaseUrl,
            serverPort = if (s.serverPort.trim() in portPresets) defaultPort else s.serverPort,
            serverRootPath = if (s.serverRootPath.trim() in rootPresets) defaultRoot else s.serverRootPath,
            connectionTestResult = null
        )
    }
    // 접속 정보가 바뀌면 이전 연결 테스트 결과는 무효 — 성공 문구를 보고
    // 잘못된 정보를 저장하는 일을 막기 위해 모든 서버 필드 변경에서 비운다.
    fun onServerBaseUrlChange(v: String) { _uiState.value = _uiState.value.copy(serverBaseUrl = v, connectionTestResult = null) }
    fun onServerPortChange(v: String) { _uiState.value = _uiState.value.copy(serverPort = v, connectionTestResult = null) }
    fun onServerRootPathChange(v: String) { _uiState.value = _uiState.value.copy(serverRootPath = v, connectionTestResult = null) }
    fun onServerUsernameChange(v: String) { _uiState.value = _uiState.value.copy(serverUsername = v, connectionTestResult = null) }
    fun onServerPasswordChange(v: String) { _uiState.value = _uiState.value.copy(serverPassword = v, connectionTestResult = null) }

    fun setShowRemotePicker(show: Boolean) { _uiState.value = _uiState.value.copy(showRemotePicker = show) }
    fun setShowLocalPicker(show: Boolean) { _uiState.value = _uiState.value.copy(showLocalPicker = show) }

    fun getTransientServerEntity(): WebDavServerEntity {
        val state = _uiState.value
        return WebDavServerEntity(
            id = state.serverId,
            name = state.serverName.ifBlank { "${state.serverProtocol} 서버" },
            protocol = state.serverProtocol,
            baseUrl = state.serverBaseUrl,
            port = state.serverPort.toIntOrNull() ?: 0,
            rootPath = state.serverRootPath.ifBlank { "/" },
            username = state.serverUsername
        )
    }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isTestingConnection = true, connectionTestResult = null)
            val server = getTransientServerEntity()
            val state = _uiState.value
            val res = remoteStorageManager.testConnection(server, state.serverPassword)
            _uiState.value = _uiState.value.copy(
                isTestingConnection = false,
                connectionTestResult = if (res.isSuccess) "연결 성공!" else "연결 실패: ${res.exceptionOrNull()?.message}"
            )
        }
    }

    fun saveJob() {
        viewModelScope.launch {
            val state = _uiState.value
            val server = getTransientServerEntity()
            val serverId = repository.saveServer(server, state.serverPassword)

            val job = DownloadJobEntity(
                id = if (jobId > 0) jobId else 0L,
                serverId = serverId,
                title = state.title.ifBlank { "새 미디어 잡" },
                remotePath = state.remotePath.ifBlank { "/" },
                localTreeUri = state.localTreeUri,
                saveToMediaStore = state.saveToMediaStore,
                mediaStoreSubfolder = state.mediaStoreSubfolder.ifBlank { "y2sync" },
                preserveTimestamp = state.preserveTimestamp,
                wifiDailyMaxCount = state.wifiDailyMaxCount.toIntOrNull() ?: 0,
                allowCellular = state.allowCellular,
                cellularDailyMaxMb = state.cellularDailyMaxMb.toLongOrNull() ?: 0L,
                cellularDailyMaxCount = state.cellularDailyMaxCount.toIntOrNull() ?: 0,
                minFreeStorageMb = state.minFreeStorageMb.toLongOrNull() ?: 1024L,
                duplicateStrategy = state.duplicateStrategy,
                autoDeleteHours = state.autoDeleteHours.toIntOrNull() ?: 0,
                autoScanIntervalMinutes = state.autoScanIntervalMinutes.toIntOrNull() ?: 60,
                executionTimeWindows = state.timeWindows.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(","),
                fileTimeCondition = FileTimeCondition(state.fileTimeMode, state.fileTimeFromMillis, state.fileTimeToMillis).serialize(),
                isActive = true
            )

            if (jobId > 0) {
                repository.updateJob(job)
            } else {
                repository.saveJob(job)
            }
            _uiState.value = _uiState.value.copy(isSaved = true)
        }
    }
}

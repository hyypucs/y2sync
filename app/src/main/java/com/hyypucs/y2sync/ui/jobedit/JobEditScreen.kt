package com.hyypucs.y2sync.ui.jobedit

import android.content.Intent
import androidx.activity.compose.BackHandler
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.FileTimeMode
import com.hyypucs.y2sync.ui.components.LocalDirectoryPickerDialog
import com.hyypucs.y2sync.ui.components.RemoteDirectoryPickerDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobEditScreen(
    viewModel: JobEditViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val initialState by viewModel.initialState.collectAsState()
    val focusManager = LocalFocusManager.current

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) {
            onNavigateBack()
        }
    }

    // 저장하지 않은 변경이 있으면 뒤로가기 전에 한 번 확인한다 —
    // 서버·경로·정책 필드가 많아 실수 한 번에 입력이 전부 날아갔다.
    // 일시적 UI 상태(연결 테스트 결과·다이얼로그 표시 등)는 변경으로 치지 않는다 —
    // 테스트만 눌러도 "저장하지 않고 나갈까요?"가 뜨면 안 된다.
    fun persistent(s: JobEditUiState) = s.copy(
        connectionTestResult = null,
        isTestingConnection = false,
        showRemotePicker = false,
        showLocalPicker = false,
        isSaved = false
    )
    val isDirty = initialState != null && !state.isSaved &&
        persistent(state) != persistent(initialState!!)
    var showDiscardDialog by remember { mutableStateOf(false) }
    fun tryNavigateBack() {
        if (isDirty) showDiscardDialog = true else onNavigateBack()
    }
    BackHandler(enabled = isDirty) { showDiscardDialog = true }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("저장하지 않고 나갈까요?") },
            text = { Text("변경한 내용이 저장되지 않았습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onNavigateBack()
                }) { Text("나가기") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("계속 편집") }
            },
        )
    }

    // 저장 전 최소 검증 (버튼을 막지 않고, 눌렀을 때 무엇이 빠졌는지 알려준다)
    var showSaveErrors by remember { mutableStateOf(false) }
    val addressMissing = state.serverBaseUrl.trim()
        .removePrefix("https://").removePrefix("http://")
        .removePrefix("smb://").removePrefix("ftp://").removePrefix("sftp://")
        .isBlank()
    val shareMissing = state.serverProtocol == "SMB" && state.serverRootPath.isBlank()
    val localMissing = !state.saveToMediaStore && state.localTreeUri.isBlank()
    // 파일 시간 범위 역전은 저장 시 차단한다 (다른 저장 검증과 같은 saveProblems 패턴).
    // state는 delegated property라 스마트 캐스트가 안 되므로 경계 값을 로컬 val로 먼저 받는다.
    val fileTimeFrom = state.fileTimeFromMillis
    val fileTimeTo = state.fileTimeToMillis
    val fileTimeRangeInvalid = state.fileTimeMode == FileTimeMode.BETWEEN &&
        fileTimeFrom != null && fileTimeTo != null && fileTimeFrom > fileTimeTo
    val saveProblems = buildList {
        if (addressMissing) add("서버 주소를 입력해 주세요")
        if (shareMissing) add("SMB 공유 폴더명을 입력해 주세요")
        if (localMissing) add("저장할 로컬 폴더를 선택해 주세요")
        if (fileTimeRangeInvalid) add("파일 시간 조건의 종료 날짜·시간이 시작 날짜·시간보다 빠릅니다")
    }

    if (state.showRemotePicker) {
        RemoteDirectoryPickerDialog(
            server = viewModel.getTransientServerEntity(),
            initialPath = state.remotePath,
            password = state.serverPassword,
            remoteStorageManager = viewModel.remoteStorageManager,
            onDismiss = { viewModel.setShowRemotePicker(false) },
            onSelectDirectory = { selectedPath ->
                viewModel.onRemotePathChange(selectedPath)
            }
        )
    }

    if (state.showLocalPicker) {
        LocalDirectoryPickerDialog(
            initialPath = state.localTreeUri,
            onDismiss = { viewModel.setShowLocalPicker(false) },
            onSelectDirectory = { selectedPath ->
                viewModel.onLocalTreeUriChange(selectedPath)
            }
        )
    }

    val directoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            // 일부 제공자는 영속 권한을 거부해 예외를 던진다 — 선택 자체는 유지한다.
            runCatching { context.contentResolver.takePersistableUriPermission(it, flags) }
            viewModel.onLocalTreeUriChange(it.toString())
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("다운로드 잡 설정") },
                navigationIcon = {
                    IconButton(onClick = { tryNavigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .imePadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("기본 정보", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onTitleChange(it) },
                label = { Text("잡 이름 (예: NAS 영상 백업 수집)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text("원격 서버 및 프로토콜 선택", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("WEBDAV", "SMB", "FTP", "SFTP").forEach { proto ->
                    FilterChip(
                        selected = state.serverProtocol == proto,
                        onClick = { viewModel.onServerProtocolChange(proto) },
                        label = { Text(proto) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = state.serverBaseUrl,
                    onValueChange = { viewModel.onServerBaseUrlChange(it) },
                    label = { Text(if (state.serverProtocol == "SMB") "호스트/IP (예: 192.168.1.100)" else "서버 URL/호스트") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = showSaveErrors && addressMissing,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) },
                    ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedTextField(
                    value = state.serverPort,
                    onValueChange = { viewModel.onServerPortChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                    label = { Text("포트") },
                    placeholder = { Text("0=기본") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) },
                    ),
                    singleLine = true,
                    modifier = Modifier.width(110.dp)
                )
            }

            OutlinedTextField(
                value = state.serverRootPath,
                onValueChange = { viewModel.onServerRootPathChange(it) },
                label = {
                    Text(
                        when (state.serverProtocol) {
                            "SMB" -> "공유 폴더명 (Share Name, 예: video 또는 public)"
                            "WEBDAV" -> "루트 경로 (예: /remote.php/webdav 또는 /)"
                            else -> "루트 경로 (예: /)"
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = showSaveErrors && shareMissing,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )

            OutlinedTextField(
                value = state.serverUsername,
                onValueChange = { viewModel.onServerUsernameChange(it) },
                label = { Text("아이디 / 계정명") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )
            var passwordVisible by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = state.serverPassword,
                onValueChange = { viewModel.onServerPasswordChange(it) },
                label = { Text("비밀번호") },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "비밀번호 숨기기" else "비밀번호 표시",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() },
                ),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { viewModel.testConnection() },
                    enabled = !state.isTestingConnection
                ) {
                    Text(if (state.isTestingConnection) "연결 확인 중..." else "${state.serverProtocol} 연결 테스트")
                }
                if (state.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            state.connectionTestResult?.let {
                val isSuccess = it.startsWith("연결 성공")
                Text(
                    text = it,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("원격 및 저장소 설정", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.remotePath,
                    onValueChange = { viewModel.onRemotePathChange(it) },
                    label = { Text("원격 대상 디렉토리 (예: /videos)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { viewModel.setShowRemotePicker(true) },
                    modifier = Modifier.height(56.dp),
                    enabled = !addressMissing
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("탐색")
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("갤러리에 저장 (MediaStore)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Pictures 폴더에 직접 저장하여 구글포토가 자동 백업하도록 연동합니다.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = state.saveToMediaStore,
                            onCheckedChange = { viewModel.onSaveToMediaStoreChange(it) }
                        )
                    }

                    if (state.saveToMediaStore) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.mediaStoreSubfolder,
                            onValueChange = { viewModel.onMediaStoreSubfolderChange(it) },
                            label = { Text("하위 폴더명 (예: y2sync -> Pictures/y2sync)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                }
            }

            if (!state.saveToMediaStore) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { viewModel.setShowLocalPicker(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.localTreeUri.isBlank()) "로컬 디렉토리 탐색 선택" else "로컬 폴더 변경")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = { directoryLauncher.launch(null) }) {
                        Text("시스템 폴더 선택")
                    }
                }
                if (showSaveErrors && localMissing) {
                    Text(
                        text = "다운로드한 파일을 저장할 로컬 폴더를 선택해 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (state.localTreeUri.isNotBlank()) {
                    Text(
                        text = "선택된 경로/URI: ${state.localTreeUri}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // 원본 파일 생성/수정 시간 유지 스위치
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("원본 파일 생성/수정 시간 유지", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "다운로드 시 파일 날짜를 다운로드 시점이 아닌 서버 원본의 촬영/수정 날짜로 보존합니다 (구글포토/갤러리 타임라인 정렬 보장).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.preserveTimestamp,
                        onCheckedChange = { viewModel.onPreserveTimestampChange(it) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("기기 저장공간 안전장치", style = MaterialTheme.typography.titleMedium)
            Text(
                "현재 기기 사용 가능 여유 공간: ${state.currentDeviceFreeMb} MB",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = state.minFreeStorageMb,
                onValueChange = { viewModel.onMinFreeStorageMbChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                label = { Text("최소 보장 잔여 용량 (MB 단위, 기본: 1024MB = 1GB)") },
                supportingText = {
                    Text(
                        if (state.minFreeStorageMb == "0") {
                            "0으로 두면 저장공간이 가득 차도 차단을 못 해 다운로드가 실패할 수 있습니다."
                        } else {
                            "기기 남은 공간이 이 수치 이하로 떨어지면 다운로드를 자동 차단합니다."
                        }
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 중복 파일 처리 정책
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("로컬 중복 파일 처리 정책", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "다운로드 이력이 없더라도 기기(갤러리/폴더)에 동일 파일이 이미 존재할 때 동작을 결정합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    // 옵션 1: 스킵
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (state.duplicateStrategy == "SKIP")
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            width = if (state.duplicateStrategy == "SKIP") 2.dp else 1.dp,
                            color = if (state.duplicateStrategy == "SKIP")
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.onDuplicateStrategyChange("SKIP") }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.duplicateStrategy == "SKIP",
                                onClick = { viewModel.onDuplicateStrategyChange("SKIP") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "스킵 (권장)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (state.duplicateStrategy == "SKIP")
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "파일 크기가 같으면 네트워크 다운로드 없이 즉시 완료 처리합니다. (트래픽 절약)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.duplicateStrategy == "SKIP")
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 옵션 2: 덮어쓰기
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (state.duplicateStrategy == "OVERWRITE")
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            width = if (state.duplicateStrategy == "OVERWRITE") 2.dp else 1.dp,
                            color = if (state.duplicateStrategy == "OVERWRITE")
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.onDuplicateStrategyChange("OVERWRITE") }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.duplicateStrategy == "OVERWRITE",
                                onClick = { viewModel.onDuplicateStrategyChange("OVERWRITE") }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "기존 파일 삭제 후 덮어쓰기",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (state.duplicateStrategy == "OVERWRITE")
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "로컬에 남아있는 기존 파일을 먼저 지우고 새로 다운로드합니다. (중복 복사본 방지)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.duplicateStrategy == "OVERWRITE")
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("네트워크 조건별 일일 다운로드 제한 정책", style = MaterialTheme.typography.titleMedium)

            // Wi-Fi 정책
            OutlinedTextField(
                value = state.wifiDailyMaxCount,
                onValueChange = { viewModel.onWifiDailyMaxCountChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                label = { Text("Wi-Fi 일일 최대 다운로드 개수 (기본: 1000, 0: 무제한)") },
                supportingText = {
                    val count = state.wifiDailyMaxCount.toIntOrNull() ?: 0
                    if (count > 0) {
                        Text("Wi-Fi 환경에서 하루 최대 ${count}개까지 다운로드합니다.")
                    } else {
                        Text("0으로 설정 시 Wi-Fi 연결 중에는 개수 제한 없이 다운로드합니다.")
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Wi-Fi에서만 다운로드 (셀룰러 차단) 토글
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Wi-Fi에서만 다운로드", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (!state.allowCellular) {
                            "Wi-Fi에 연결되었을 때만 동기화합니다 (모바일 데이터 차단)."
                        } else {
                            "모바일 데이터(4G/5G) 환경에서도 설정된 일일 한도 내에서 동기화합니다."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = !state.allowCellular,
                    onCheckedChange = { wifiOnlyChecked ->
                        viewModel.onAllowCellularChange(!wifiOnlyChecked)
                    }
                )
            }

            // 'Wi-Fi에서만 다운로드'가 OFF인 경우(즉 모바일 데이터 허용 시) 모바일 limit 세팅 화면 표시
            if (state.allowCellular) {
                OutlinedTextField(
                    value = state.cellularDailyMaxMb,
                    onValueChange = { viewModel.onCellularDailyMaxMbChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                    label = { Text("모바일 일일 MB 한도 (기본: 500MB, 0: 무제한)") },
                    supportingText = {
                        val mb = state.cellularDailyMaxMb.toLongOrNull() ?: 0L
                        if (mb > 0L) {
                            Text("모바일 데이터로 하루 최대 ${mb}MB까지 전송 후 자동 중단합니다.")
                        } else {
                            Text("0으로 설정 시 모바일 데이터 용량 제한을 적용하지 않습니다.")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.cellularDailyMaxCount,
                    onValueChange = { viewModel.onCellularDailyMaxCountChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                    label = { Text("모바일 일일 파일 수 (기본: 100개, 0: 무제한)") },
                    supportingText = {
                        val count = state.cellularDailyMaxCount.toIntOrNull() ?: 0
                        if (count > 0) {
                            Text("모바일 데이터 환경에서 하루 최대 ${count}개까지 다운로드합니다.")
                        } else {
                            Text("0으로 설정 시 모바일 데이터 개수 제한을 적용하지 않습니다.")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = state.autoDeleteHours,
                onValueChange = { viewModel.onAutoDeleteHoursChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                label = { Text("구글포토 백업 후 로컬 자동 삭제 대기 시간 (시간 단위, 0: 삭제 안함)") },
                supportingText = {
                    val hours = state.autoDeleteHours.toIntOrNull() ?: 0
                    if (hours > 0) {
                        Text("다운로드 완료 후 ${hours}시간(기본 48시간 권장) 동안 보관 후 로컬에서 자동 삭제됩니다. 0으로 두면 구글포토 앱의 [기기 용량 확보] 기능으로 직접 정리할 수 있습니다.")
                    } else {
                        Text("0으로 설정되어 로컬 파일이 자동 삭제되지 않습니다. 구글포토 백업 후 구글포토 앱 내에서 수동 정리하세요.")
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.autoScanIntervalMinutes,
                onValueChange = { viewModel.onAutoScanIntervalMinutesChange(it.filter { ch -> ch.isDigit() }.take(9)) },
                label = { Text("원격 서버 신규 파일 자동 모니터링/스캔 주기 (분 단위, 0: 수동)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))
            ExecutionTimeWindowSection(
                timeWindows = state.timeWindows,
                onAddWindow = { viewModel.onAddTimeWindow(it) },
                onUpdateWindow = { idx, win -> viewModel.onUpdateTimeWindow(idx, win) },
                onRemoveWindow = { idx -> viewModel.onRemoveTimeWindow(idx) }
            )

            Spacer(modifier = Modifier.height(12.dp))
            FileTimeConditionSection(
                mode = state.fileTimeMode,
                fromMillis = state.fileTimeFromMillis,
                toMillis = state.fileTimeToMillis,
                onModeChange = { viewModel.onFileTimeModeChange(it) },
                onFromChange = { viewModel.onFileTimeFromChange(it) },
                onToChange = { viewModel.onFileTimeToChange(it) }
            )

            Spacer(modifier = Modifier.height(16.dp))
            if (showSaveErrors && saveProblems.isNotEmpty()) {
                Text(
                    text = saveProblems.joinToString("\n") { "• $it" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = {
                    if (saveProblems.isEmpty()) {
                        showSaveErrors = false
                        viewModel.saveJob()
                    } else {
                        showSaveErrors = true
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("잡 저장하기")
            }
        }
    }
}

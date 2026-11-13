package com.hyypucs.y2sync.ui.jobdetail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.network.EncodingUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobDetailScreen(
    viewModel: JobDetailViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToEdit: (Long) -> Unit
) {
    val job by viewModel.job.collectAsState()
    val pendingCount by viewModel.pendingCount.collectAsState()
    val completedCount by viewModel.completedCount.collectAsState()
    val activeTask by viewModel.activeDownloadingTask.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val downloadedFiles by viewModel.downloadedFiles.collectAsState()
    val logs by viewModel.jobLogs.collectAsState()
    val todayStats by viewModel.todayStats.collectAsState()

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    val tabTitles = listOf("진행/대기 ($pendingCount)", "완료 ($completedCount)", "로그 (${logs.size})")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(job?.title ?: "잡 상세") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
                    }
                },
                actions = {
                    IconButton(onClick = { job?.let { onNavigateToEdit(it.id) } }) {
                        Icon(Icons.Default.Edit, contentDescription = "설정 편집")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 요약 헤더 카드
            val totalScheduled = completedCount + pendingCount
            val overallProgress = if (totalScheduled > 0) completedCount.toFloat() / totalScheduled else 0f
            val percentText = (overallProgress * 100).toInt()

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("동기화 진행 현황", style = MaterialTheme.typography.labelMedium)
                            Text(
                                "$completedCount / $totalScheduled 건 완료 ($percentText%)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Switch(
                            checked = job?.isActive == true,
                            onCheckedChange = { viewModel.toggleJobActive() }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { overallProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )

                    // 오늘 다운로드 한도 및 추가 받기 버튼
                    val currentJob = job
                    if (currentJob != null && currentJob.wifiDailyMaxCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val todayDownloaded = todayStats?.wifiDownloadCount ?: 0
                        val extraGranted = todayStats?.extraDownloadCount ?: 0
                        val effectiveLimit = currentJob.wifiDailyMaxCount + extraGranted
                        val isLimitReached = todayDownloaded >= effectiveLimit

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "오늘 한도: $todayDownloaded / $effectiveLimit" +
                                    if (extraGranted > 0) " (+${extraGranted})" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isLimitReached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = { viewModel.addExtraDownloadLimit(100) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        "100",
                                        style = MaterialTheme.typography.labelSmall,
                                        softWrap = false,
                                        maxLines = 1
                                    )
                                }
                                Button(
                                    onClick = { viewModel.addExtraDownloadLimit(1000) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        "1K",
                                        style = MaterialTheme.typography.labelSmall,
                                        softWrap = false,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 현재 다운로드 중인 파일 표시
                    activeTask?.let { task ->
                        Spacer(modifier = Modifier.height(12.dp))
                        val taskProgress = if (task.totalBytes > 0) task.downloadedBytes.toFloat() / task.totalBytes else 0f
                        val taskPercent = (taskProgress * 100).toInt()
                        val currentMb = "%.1f".format(task.downloadedBytes / (1024.0 * 1024.0))
                        val totalMb = "%.1f".format(task.totalBytes / (1024.0 * 1024.0))

                        Text(
                            text = "현재 다운로드 중: ${EncodingUtils.sanitizeFileName(task.fileName)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { taskProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$currentMb MB / $totalMb MB ($taskPercent%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 탭 레이아웃
            TabRow(selectedTabIndex = selectedTabIndex) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(title) }
                    )
                }
            }

            when (selectedTabIndex) {
                0 -> PendingTasksList(tasks)
                1 -> CompletedFilesList(
                    files = downloadedFiles,
                    onDeleteFile = { file -> viewModel.deleteDownloadedFile(file) }
                )
                2 -> JobLogsList(logs)
            }
        }
    }
}

@Composable
fun PendingTasksList(tasks: List<DownloadTaskEntity>) {
    if (tasks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("대기 중이거나 진행 중인 다운로드 태스크가 없습니다.")
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tasks, key = { it.id }) { task ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                EncodingUtils.sanitizeFileName(task.fileName),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            val statusColor = when (task.status) {
                                "DOWNLOADING" -> MaterialTheme.colorScheme.primary
                                "PAUSED" -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.outline
                            }
                            Text(
                                task.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor
                            )
                        }
                        val totalMb = "%.1f".format(task.totalBytes / (1024.0 * 1024.0))
                        val currentMb = "%.1f".format(task.downloadedBytes / (1024.0 * 1024.0))
                        Text(
                            "$currentMb MB / $totalMb MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CompletedFilesList(
    files: List<DownloadedFileEntity>,
    onDeleteFile: (DownloadedFileEntity) -> Unit
) {
    var fileToDelete by remember { mutableStateOf<DownloadedFileEntity?>(null) }

    if (fileToDelete != null) {
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("파일 삭제") },
            text = { Text("'${fileToDelete?.fileName}' 파일을 기기 및 목록에서 삭제하시겠습니까?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        fileToDelete?.let { onDeleteFile(it) }
                        fileToDelete = null
                    }
                ) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("취소")
                }
            }
        )
    }

    if (files.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("다운로드 완료된 파일이 없습니다.")
        }
    } else {
        val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(files, key = { it.id }) { file ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (file.isSkipped) Icons.Default.FastForward else Icons.Default.CheckCircle,
                            contentDescription = if (file.isSkipped) "스킵됨" else "완료됨",
                            tint = if (file.isSkipped) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(EncodingUtils.sanitizeFileName(file.fileName), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
                                if (file.isSkipped) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            "스킵",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            val sizeMb = "%.2f".format(file.fileSize / (1024.0 * 1024.0))
                            val statusLabel = if (file.isSkipped) "로컬 중복 스킵" else "다운로드 완료"
                            Text(
                                "$sizeMb MB · $statusLabel · ${dateFormat.format(Date(file.downloadedAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { fileToDelete = file }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "파일 삭제",
                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JobLogsList(logs: List<SyncLogEntity>) {
    if (logs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("기록된 동기화 로그가 없습니다.")
        }
    } else {
        val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(logs, key = { it.id }) { log ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                log.logType,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (log.logType) {
                                    "ERROR" -> MaterialTheme.colorScheme.error
                                    "WARNING" -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                            Text(
                                dateFormat.format(Date(log.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        if (log.fileName.isNotBlank()) {
                            val displayPath = if (log.remotePath.isNotBlank()) log.remotePath else log.fileName
                            Text(
                                EncodingUtils.sanitizeFileName(displayPath),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                        Text(
                            log.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

package com.hyypucs.y2sync.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.network.RemoteStorageManager
import com.hyypucs.y2sync.data.network.WebDavResource
import kotlinx.coroutines.launch

@Composable
fun RemoteDirectoryPickerDialog(
    server: WebDavServerEntity,
    initialPath: String,
    password: String,
    remoteStorageManager: RemoteStorageManager,
    onDismiss: () -> Unit,
    onSelectDirectory: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var currentPath by remember {
        val start = if (initialPath.isNotBlank() && initialPath != "/") initialPath else server.rootPath.ifBlank { "/" }
        mutableStateOf(start)
    }
    var resources by remember { mutableStateOf<List<WebDavResource>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun loadPath(path: String) {
        scope.launch {
            isLoading = true
            errorMessage = null
            val result = remoteStorageManager.listResources(server, path, password)
            if (result.isSuccess) {
                resources = result.getOrNull().orEmpty().sortedWith(
                    compareBy({ !it.isDirectory }, { it.name.lowercase() })
                )
            } else {
                errorMessage = result.exceptionOrNull()?.message ?: "목록 로딩 실패"
            }
            isLoading = false
        }
    }

    LaunchedEffect(currentPath) {
        loadPath(currentPath)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("${server.protocol} 원격 폴더 선택", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canGoUp = currentPath != "/" && currentPath != server.rootPath.trimEnd('/')
                    if (canGoUp) {
                        IconButton(onClick = {
                            val trimmed = currentPath.trimEnd('/')
                            val parent = trimmed.substringBeforeLast('/', "/")
                            currentPath = if (parent.isEmpty()) "/" else parent
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "상위 폴더")
                        }
                    }
                    Text(
                        text = currentPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 350.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else if (errorMessage != null) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (resources.isEmpty()) {
                    Text("하위 폴더나 파일이 없습니다.", modifier = Modifier.align(Alignment.Center))
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(resources, key = { it.path }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = item.isDirectory) {
                                        currentPath = item.path
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (item.isDirectory) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                                    )
                                    if (!item.isDirectory) {
                                        Text(
                                            text = "${item.contentLength / 1024} KB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSelectDirectory(currentPath)
                    onDismiss()
                }
            ) {
                Icon(Icons.Default.Check, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("이 폴더 선택")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

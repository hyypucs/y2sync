package com.hyypucs.y2sync.worker

import androidx.documentfile.provider.DocumentFile

object SyncPathHelper {

    /**
     * 원격 잡 기준 루트 경로와 원격 파일 전체 경로로부터
     * 상대 디렉터리 경로(Relative Directory Path)를 계산합니다.
     * 예: jobRoot = "/Photos", remoteFilePath = "/Photos/2024/trip/img.jpg" -> "2024/trip"
     */
    fun calculateRelativeDirectory(jobRoot: String, remoteFilePath: String): String {
        val normRoot = jobRoot.trim().replace('\\', '/').trim('/')
        val normPath = remoteFilePath.trim().replace('\\', '/').trim('/')

        val remoteDir = if (normPath.contains('/')) {
            normPath.substringBeforeLast('/')
        } else {
            ""
        }

        if (remoteDir.isEmpty() || normRoot == remoteDir) {
            return ""
        }

        return if (normRoot.isNotEmpty() && remoteDir.startsWith(normRoot)) {
            remoteDir.removePrefix(normRoot).trim('/')
        } else {
            remoteDir
        }
    }

    /**
     * MediaStore에 저장할 subFolder 경로를 구성합니다.
     * 기본 subfolder(예: "y2sync") 뒤에 상대 디렉터리 경로를 결합합니다.
     * 예: baseSubFolder = "y2sync", relDir = "2024/trip" -> "y2sync/2024/trip"
     */
    fun resolveMediaStoreSubfolder(baseSubFolder: String, jobRoot: String, remoteFilePath: String): String {
        val base = baseSubFolder.ifBlank { "y2sync" }.trim().replace('\\', '/').trim('/')
        val relDir = calculateRelativeDirectory(jobRoot, remoteFilePath)
        return if (relDir.isNotEmpty()) {
            "$base/$relDir"
        } else {
            base
        }
    }

    /**
     * SAF DocumentFile 트리 내에서 상대 경로에 해당하는 디렉터리를 재귀적으로 찾거나 생성합니다.
     * 예: localRootDir 아래에 "2024" -> "trip" 폴더를 찾아 없으면 createDirectory 수행
     */
    fun getOrCreateSubDirectory(localRootDir: DocumentFile, relPath: String): DocumentFile {
        val segments = relPath.trim().replace('\\', '/').split('/').filter { it.isNotBlank() }
        var currentDir = localRootDir
        for (segment in segments) {
            val existing = currentDir.findFile(segment)
            currentDir = if (existing != null && existing.isDirectory) {
                existing
            } else {
                currentDir.createDirectory(segment) ?: currentDir
            }
        }
        return currentDir
    }
}

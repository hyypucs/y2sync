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

        // 세그먼트 경계로만 루트를 제거한다. 단순 startsWith는 "/Photos" 잡에서
        // "/Photos2/a.jpg"를 "2"로 잘못 잘라낸다.
        val rel = if (normRoot.isNotEmpty() && remoteDir.startsWith("$normRoot/")) {
            remoteDir.removePrefix("$normRoot/")
        } else {
            remoteDir
        }
        return safeSegments(rel).joinToString("/")
    }

    /**
     * 원격 서버가 준 경로에서 빈 세그먼트, ".", ".."를 제거한다.
     * ".."가 남으면 MediaStore(API 28 이하 DATA 경로)나 SAF 트리 밖으로 빠져나갈 수 있다.
     */
    fun safeSegments(path: String): List<String> =
        path.replace('\\', '/').split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

    /**
     * MediaStore에 저장할 subFolder 경로를 구성합니다.
     * 기본 subfolder(예: "y2sync") 뒤에 상대 디렉터리 경로를 결합합니다.
     * 예: baseSubFolder = "y2sync", relDir = "2024/trip" -> "y2sync/2024/trip"
     */
    fun resolveMediaStoreSubfolder(baseSubFolder: String, jobRoot: String, remoteFilePath: String): String {
        val base = safeSegments(baseSubFolder).joinToString("/").ifBlank { "y2sync" }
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
        val segments = safeSegments(relPath)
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

    /**
     * 지정한 상대 경로 상의 하위 디렉터리들을 역순(가장 깊은 디렉터리부터)으로 확인하여,
     * 자식 파일/폴더가 하나도 없으면 삭제합니다.
     * 예: "2024/trip" -> "2024/trip"이 비어있으면 삭제, 그 후 "2024"가 비어있으면 삭제
     */
    fun cleanEmptySubDirectories(localRootDir: DocumentFile, relPath: String) {
        val segments = safeSegments(relPath)
        if (segments.isEmpty()) return

        val dirChain = mutableListOf<DocumentFile>()
        var currentDir = localRootDir
        for (segment in segments) {
            val child = currentDir.findFile(segment)
            if (child != null && child.isDirectory) {
                dirChain.add(child)
                currentDir = child
            } else {
                break
            }
        }

        for (i in dirChain.indices.reversed()) {
            val dir = dirChain[i]
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                null
            }
            if (children != null && children.isEmpty()) {
                try {
                    dir.delete()
                } catch (_: Exception) {
                }
            } else {
                break
            }
        }
    }
}

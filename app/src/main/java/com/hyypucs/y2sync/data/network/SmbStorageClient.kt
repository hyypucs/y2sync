package com.hyypucs.y2sync.data.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.net.URI
import java.util.EnumSet
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmbStorageClient @Inject constructor() : RemoteStorageClient {

    private fun extractHost(baseUrl: String): String {
        return try {
            val cleaned = if (baseUrl.startsWith("smb://")) baseUrl else "smb://$baseUrl"
            URI(cleaned).host ?: baseUrl.replace("smb://", "").substringBefore("/").substringBefore(":")
        } catch (_: Exception) {
            baseUrl.replace("smb://", "").substringBefore("/").substringBefore(":")
        }
    }

    private fun extractShareAndRelativePath(rootPath: String, path: String): Pair<String, String> {
        val fullCombined = if (path.startsWith(rootPath)) path else "$rootPath/$path"
        val trimmed = fullCombined.trim('/').replace("\\", "/")
        val shareName = trimmed.substringBefore("/")
        val relative = if (trimmed.contains("/")) trimmed.substringAfter("/") else ""
        return Pair(shareName, relative)
    }

    override suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            val client = SMBClient()
            try {
                val host = extractHost(server.baseUrl)
                val port = if (server.port > 0) server.port else 445
                val connection = client.connect(host, port)
                val authContext = AuthenticationContext(server.username, password.toCharArray(), "")
                val session = connection.authenticate(authContext)

                val (shareName, _) = extractShareAndRelativePath(server.rootPath, "")
                if (shareName.isNotBlank()) {
                    val share = session.connectShare(shareName) as? DiskShare
                    share?.close()
                }
                session.close()
                connection.close()
                Result.success(true)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                client.close()
            }
        }
    }

    override suspend fun listResources(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        depth: String
    ): Result<List<WebDavResource>> {
        return withContext(Dispatchers.IO) {
            val client = SMBClient()
            var connectionRef: com.hierynomus.smbj.connection.Connection? = null
            var sessionRef: com.hierynomus.smbj.session.Session? = null
            var shareRef: DiskShare? = null
            try {
                val host = extractHost(server.baseUrl)
                val port = if (server.port > 0) server.port else 445
                val connection = client.connect(host, port)
                connectionRef = connection
                val authContext = AuthenticationContext(server.username, password.toCharArray(), "")
                val session = connection.authenticate(authContext)
                sessionRef = session

                val (shareName, relativePath) = extractShareAndRelativePath(server.rootPath, remotePath)
                if (shareName.isBlank()) {
                    throw IllegalStateException("SMB 공유 이름이 비어 있습니다. 서버 루트 경로에 공유 폴더 이름을 포함해 주세요.")
                }
                val share = session.connectShare(shareName) as DiskShare
                shareRef = share

                val smbPath = relativePath.replace("/", "\\")
                val files = share.list(smbPath)
                val resultList = mutableListOf<WebDavResource>()

                for (f in files) {
                    val name = f.fileName
                    if (name == "." || name == "..") continue

                    val isDir = (f.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                    val childPath = if (remotePath.endsWith("/")) "$remotePath$name" else "$remotePath/$name"

                    resultList.add(
                        WebDavResource(
                            name = name,
                            path = childPath,
                            isDirectory = isDir,
                            contentLength = f.endOfFile,
                            // changeTime(메타데이터 변경 시각)·toString()은 파싱되지 않아 시각 보존이 동작하지 않았다.
                            // 파일 내용 수정 시각을 epoch ms 숫자로 넘긴다.
                            lastModified = f.lastWriteTime.toEpochMillis().toString()
                        )
                    )
                }

                Result.success(resultList)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                try { shareRef?.close() } catch (_: Exception) {}
                try { sessionRef?.close() } catch (_: Exception) {}
                try { connectionRef?.close() } catch (_: Exception) {}
                try { client.close() } catch (_: Exception) {}
            }
        }
    }

    override fun openDownloadStream(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        bytesDownloaded: Long
    ): DownloadStreamResult {
        val client = SMBClient()
        val host = extractHost(server.baseUrl)
        val port = if (server.port > 0) server.port else 445
        val connection = client.connect(host, port)
        val authContext = AuthenticationContext(server.username, password.toCharArray(), "")
        val session = connection.authenticate(authContext)

        val (shareName, relativePath) = extractShareAndRelativePath(server.rootPath, remotePath)
        if (shareName.isBlank()) {
            try { session.close() } catch (_: Exception) {}
            try { connection.close() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
            throw IllegalStateException("SMB 공유 이름이 비어 있습니다. 서버 루트 경로에 공유 폴더 이름을 포함해 주세요.")
        }
        val share = session.connectShare(shareName) as DiskShare

        val file = share.openFile(
            relativePath.replace("/", "\\"),
            EnumSet.of(AccessMask.GENERIC_READ),
            EnumSet.noneOf(com.hierynomus.msfscc.FileAttributes::class.java),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            EnumSet.noneOf(SMB2CreateOptions::class.java)
        )

        val inputStream = file.inputStream
        var isPartial = false
        if (bytesDownloaded > 0L) {
            // InputStream.skip()은 한 번에 요청량 전체를 건너뜀을 보장하지 않아 루프로 전진시킨다.
            // skip이 진전 없으면 읽어서 버리는 방식으로 대체한다.
            var remaining = bytesDownloaded
            val discard = ByteArray(8192)
            try {
                while (remaining > 0L) {
                    val skipped = inputStream.skip(remaining)
                    if (skipped > 0L) {
                        remaining -= skipped
                        continue
                    }
                    val read = inputStream.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                    if (read == -1) break
                    remaining -= read
                }
            } catch (e: Exception) {
                try { inputStream.close() } catch (_: Exception) {}
                try { file.close() } catch (_: Exception) {}
                try { share.close() } catch (_: Exception) {}
                try { session.close() } catch (_: Exception) {}
                try { connection.close() } catch (_: Exception) {}
                try { client.close() } catch (_: Exception) {}
                throw e
            }
            if (remaining > 0L) {
                // 파일 끝을 초과했거나 오프셋 전진 실패 — 자원 해제 후 이어받기 불가로 알린다
                try { inputStream.close() } catch (_: Exception) {}
                try { file.close() } catch (_: Exception) {}
                try { share.close() } catch (_: Exception) {}
                try { session.close() } catch (_: Exception) {}
                try { connection.close() } catch (_: Exception) {}
                try { client.close() } catch (_: Exception) {}
                throw RangeNotSupportedException("SMB skip failed: requested $bytesDownloaded, remaining $remaining")
            }
            isPartial = true
        }

        val compositeCloseable = Closeable {
            try { inputStream.close() } catch (_: Exception) {}
            try { file.close() } catch (_: Exception) {}
            try { share.close() } catch (_: Exception) {}
            try { session.close() } catch (_: Exception) {}
            try { connection.close() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }

        return DownloadStreamResult(compositeCloseable, inputStream, isPartial)
    }
}

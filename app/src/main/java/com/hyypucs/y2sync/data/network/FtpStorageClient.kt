package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import java.io.Closeable
import java.io.InputStream
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FtpStorageClient @Inject constructor() : RemoteStorageClient {

    private fun extractHost(baseUrl: String): String {
        return try {
            val cleaned = if (baseUrl.startsWith("ftp://")) baseUrl else "ftp://$baseUrl"
            URI(cleaned).host ?: baseUrl.replace("ftp://", "").substringBefore("/").substringBefore(":")
        } catch (_: Exception) {
            baseUrl.replace("ftp://", "").substringBefore("/").substringBefore(":")
        }
    }

    private fun createConnectedFtpClient(server: WebDavServerEntity, password: String): FTPClient {
        val ftp = FTPClient()
        ftp.connectTimeout = 15000
        val host = extractHost(server.baseUrl)
        val port = if (server.port > 0) server.port else 21
        ftp.connect(host, port)
        val reply = ftp.replyCode
        if (!FTPReply.isPositiveCompletion(reply)) {
            ftp.disconnect()
            throw IllegalStateException("FTP connection refused: $reply")
        }

        val loginOk = ftp.login(server.username, password)
        if (!loginOk) {
            ftp.disconnect()
            throw IllegalStateException("FTP login failed for user ${server.username}")
        }

        ftp.enterLocalPassiveMode()
        ftp.setFileType(FTP.BINARY_FILE_TYPE)
        return ftp
    }

    override suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val ftp = createConnectedFtpClient(server, password)
                ftp.logout()
                ftp.disconnect()
                Result.success(true)
            } catch (e: Exception) {
                Result.failure(e)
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
            val ftp = createConnectedFtpClient(server, password)
            try {
                val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
                val files = ftp.listFiles(targetPath)
                val list = mutableListOf<WebDavResource>()

                for (f in files) {
                    val name = f.name
                    if (name == "." || name == "..") continue
                    val isDir = f.isDirectory
                    val childPath = if (targetPath.endsWith("/")) "$targetPath$name" else "$targetPath/$name"

                    list.add(
                        WebDavResource(
                            name = name,
                            path = childPath,
                            isDirectory = isDir,
                            contentLength = f.size,
                            lastModified = f.timestamp?.time?.toString()
                        )
                    )
                }

                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                try { if (ftp.isConnected) { ftp.logout(); ftp.disconnect() } } catch (_: Exception) {}
            }
        }
    }

    override fun openDownloadStream(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        bytesDownloaded: Long
    ): DownloadStreamResult {
        val ftp = createConnectedFtpClient(server, password)
        var isPartial = false
        if (bytesDownloaded > 0L) {
            ftp.setRestartOffset(bytesDownloaded)
            val replyCode = ftp.replyCode
            // 350 Restarting at ... 또는 긍정 응답
            if (FTPReply.isPositiveIntermediate(replyCode) || FTPReply.isPositiveCompletion(replyCode)) {
                isPartial = true
            } else {
                // 서버가 REST 커맨드(이어받기)를 지원하지 않는 경우
                ftp.logout()
                ftp.disconnect()
                throw RangeNotSupportedException("FTP REST command not supported (reply: $replyCode)")
            }
        }

        val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
        val inputStream = ftp.retrieveFileStream(targetPath)
        if (inputStream == null) {
            val reply = ftp.replyString
            ftp.disconnect()
            if (bytesDownloaded > 0L) {
                // 오프셋 지정 후 파일 스트림 열기 실패 시 이어받기 미지원일 확률 높음
                throw RangeNotSupportedException("FTP retrieveFileStream failed with offset: $reply")
            }
            throw IllegalStateException("FTP retrieveFileStream failed: $reply")
        }

        val compositeCloseable = Closeable {
            try { inputStream.close() } catch (_: Exception) {}
            try { ftp.completePendingCommand() } catch (_: Exception) {}
            try { ftp.logout() } catch (_: Exception) {}
            try { ftp.disconnect() } catch (_: Exception) {}
        }

        return DownloadStreamResult(compositeCloseable, inputStream, isPartial)
    }
}

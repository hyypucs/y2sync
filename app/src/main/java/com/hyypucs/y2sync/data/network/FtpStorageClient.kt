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
            try {
                val ftp = createConnectedFtpClient(server, password)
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

                ftp.logout()
                ftp.disconnect()
                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override fun openDownloadStream(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        bytesDownloaded: Long
    ): Pair<Closeable, InputStream> {
        val ftp = createConnectedFtpClient(server, password)
        if (bytesDownloaded > 0L) {
            ftp.setRestartOffset(bytesDownloaded)
        }

        val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
        val inputStream = ftp.retrieveFileStream(targetPath)
            ?: throw IllegalStateException("FTP retrieveFileStream failed: ${ftp.replyString}")

        val compositeCloseable = Closeable {
            try { inputStream.close() } catch (_: Exception) {}
            try { ftp.completePendingCommand() } catch (_: Exception) {}
            try { ftp.logout() } catch (_: Exception) {}
            try { ftp.disconnect() } catch (_: Exception) {}
        }

        return Pair(compositeCloseable, inputStream)
    }
}

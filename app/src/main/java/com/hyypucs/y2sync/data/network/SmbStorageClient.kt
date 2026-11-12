package com.hyypucs.y2sync.data.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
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
            try {
                val host = extractHost(server.baseUrl)
                val port = if (server.port > 0) server.port else 445
                val connection = client.connect(host, port)
                val authContext = AuthenticationContext(server.username, password.toCharArray(), "")
                val session = connection.authenticate(authContext)

                val (shareName, relativePath) = extractShareAndRelativePath(server.rootPath, remotePath)
                val share = session.connectShare(shareName) as DiskShare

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
                            lastModified = f.changeTime.toString()
                        )
                    )
                }

                share.close()
                session.close()
                connection.close()
                client.close()
                Result.success(resultList)
            } catch (e: Exception) {
                client.close()
                Result.failure(e)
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
        val share = session.connectShare(shareName) as DiskShare

        val file = share.openFile(
            relativePath.replace("/", "\\"),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null
        )

        val inputStream = file.inputStream
        var isPartial = false
        if (bytesDownloaded > 0L) {
            val skipped = inputStream.skip(bytesDownloaded)
            if (skipped < bytesDownloaded) {
                // skip에 실패했거나 파일 끝을 초과한 경우
                throw RangeNotSupportedException("SMB skip failed: requested $bytesDownloaded, skipped $skipped")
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

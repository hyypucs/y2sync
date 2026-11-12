package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.net.URI
import java.util.Vector
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SftpStorageClient @Inject constructor() : RemoteStorageClient {

    private fun extractHost(baseUrl: String): String {
        return try {
            val cleaned = if (baseUrl.startsWith("sftp://")) baseUrl else "sftp://$baseUrl"
            URI(cleaned).host ?: baseUrl.replace("sftp://", "").substringBefore("/").substringBefore(":")
        } catch (_: Exception) {
            baseUrl.replace("sftp://", "").substringBefore("/").substringBefore(":")
        }
    }

    private fun createConnectedSession(server: WebDavServerEntity, password: String): Pair<Session, ChannelSftp> {
        val jsch = JSch()
        val host = extractHost(server.baseUrl)
        val port = if (server.port > 0) server.port else 22
        val session = jsch.getSession(server.username, host, port)
        session.setPassword(password)
        session.setConfig("StrictHostKeyChecking", "no")
        session.connect(15000)

        val channel = session.openChannel("sftp") as ChannelSftp
        channel.connect(15000)
        return Pair(session, channel)
    }

    override suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val (session, channel) = createConnectedSession(server, password)
                channel.disconnect()
                session.disconnect()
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
                val (session, channel) = createConnectedSession(server, password)
                val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
                val vector: Vector<ChannelSftp.LsEntry> = channel.ls(targetPath) as Vector<ChannelSftp.LsEntry>
                val list = mutableListOf<WebDavResource>()

                for (entry in vector) {
                    val name = entry.filename
                    if (name == "." || name == "..") continue
                    val isDir = entry.attrs.isDir
                    val childPath = if (targetPath.endsWith("/")) "$targetPath$name" else "$targetPath/$name"

                    list.add(
                        WebDavResource(
                            name = name,
                            path = childPath,
                            isDirectory = isDir,
                            contentLength = entry.attrs.size,
                            lastModified = entry.attrs.mTime.toString()
                        )
                    )
                }

                channel.disconnect()
                session.disconnect()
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
    ): DownloadStreamResult {
        val (session, channel) = createConnectedSession(server, password)
        val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
        val inputStream = try {
            channel.get(targetPath, null, bytesDownloaded)
        } catch (e: Exception) {
            channel.disconnect()
            session.disconnect()
            if (bytesDownloaded > 0L) {
                throw RangeNotSupportedException("SFTP skip offset failed: ${e.message}")
            }
            throw e
        }

        val compositeCloseable = Closeable {
            try { inputStream.close() } catch (_: Exception) {}
            try { channel.disconnect() } catch (_: Exception) {}
            try { session.disconnect() } catch (_: Exception) {}
        }

        return DownloadStreamResult(compositeCloseable, inputStream, isPartial = bytesDownloaded > 0L)
    }
}

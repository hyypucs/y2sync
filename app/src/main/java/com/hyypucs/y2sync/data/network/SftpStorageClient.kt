package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.security.SecurityStorage
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.net.URI
import java.util.Vector
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SftpStorageClient @Inject constructor(
    private val securityStorage: SecurityStorage
) : RemoteStorageClient {

    /**
     * TOFU(Trust On First Use) 호스트 키 검증.
     * 최초 접속 시 서버 호스트 키를 암호화 저장소에 보관하고, 이후 접속에서는 대조한다.
     * 키 교환 단계(인증 전)에서 검증되므로 키가 바뀌면 비밀번호가 전송되기 전에 연결이 거부된다.
     */
    private inner class TofuHostKeyRepository(private val serverId: Long) : HostKeyRepository {
        override fun check(host: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.NOT_INCLUDED
            val encoded = java.util.Base64.getEncoder().encodeToString(key)
            val stored = securityStorage.getSftpHostKey(serverId)
            return when {
                stored == null -> {
                    securityStorage.saveSftpHostKey(serverId, encoded)
                    HostKeyRepository.OK
                }
                stored == encoded -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "y2sync-tofu-$serverId"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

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
        jsch.setHostKeyRepository(TofuHostKeyRepository(server.id))
        val host = extractHost(server.baseUrl)
        val port = if (server.port > 0) server.port else 22
        val session = jsch.getSession(server.username, host, port)
        session.setPassword(password)
        session.setConfig("StrictHostKeyChecking", "yes")
        session.connect(15000)

        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(15000)
        } catch (e: Exception) {
            try { session.disconnect() } catch (_: Exception) {}
            throw e
        }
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
            var session: Session? = null
            var channel: ChannelSftp? = null
            try {
                val connected = createConnectedSession(server, password)
                session = connected.first
                channel = connected.second
                val targetPath = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
                val vector: Vector<ChannelSftp.LsEntry> = connected.second.ls(targetPath) as Vector<ChannelSftp.LsEntry>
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

                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                try { channel?.disconnect() } catch (_: Exception) {}
                try { session?.disconnect() } catch (_: Exception) {}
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

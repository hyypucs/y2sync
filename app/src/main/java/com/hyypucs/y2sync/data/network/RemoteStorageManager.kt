package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import java.io.Closeable
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteStorageManager @Inject constructor(
    private val webDavClient: WebDavClient,
    private val smbClient: SmbStorageClient,
    private val ftpClient: FtpStorageClient,
    private val sftpClient: SftpStorageClient
) {
    fun getClient(protocol: String): RemoteStorageClient {
        return when (protocol.uppercase()) {
            "SMB" -> smbClient
            "FTP" -> ftpClient
            "SFTP" -> sftpClient
            else -> webDavClient
        }
    }

    suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean> {
        return getClient(server.protocol).testConnection(server, password)
    }

    suspend fun listResources(
        server: WebDavServerEntity,
        remotePath: String,
        password: String
    ): Result<List<WebDavResource>> {
        return getClient(server.protocol).listResources(server, remotePath, password)
    }

    fun openDownloadStream(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        bytesDownloaded: Long = 0L
    ): Pair<Closeable, InputStream> {
        return getClient(server.protocol).openDownloadStream(server, remotePath, password, bytesDownloaded)
    }
}

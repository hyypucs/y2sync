package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import java.io.Closeable
import java.io.InputStream

interface RemoteStorageClient {
    suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean>
    suspend fun listResources(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        depth: String = "1"
    ): Result<List<WebDavResource>>
    fun openDownloadStream(
        server: WebDavServerEntity,
        remotePath: String,
        password: String,
        bytesDownloaded: Long = 0L
    ): Pair<Closeable, InputStream>
}

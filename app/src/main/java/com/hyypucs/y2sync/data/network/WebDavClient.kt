package com.hyypucs.y2sync.data.network

import com.hyypucs.y2sync.data.model.WebDavServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.Closeable
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebDavClient @Inject constructor() : RemoteStorageClient {

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val propFindXmlBody = """
        <?xml version="1.0" encoding="utf-8" ?>
        <D:propfind xmlns:D="DAV:">
            <D:prop>
                <D:resourcetype/>
                <D:getcontentlength/>
                <D:getlastmodified/>
            </D:prop>
        </D:propfind>
    """.trimIndent()

    override suspend fun testConnection(server: WebDavServerEntity, password: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val fullUrl = buildFullUrl(server.baseUrl, server.rootPath)
                val request = Request.Builder()
                    .url(fullUrl)
                    .header("Authorization", Credentials.basic(server.username, password))
                    .header("Depth", "0")
                    .method("PROPFIND", propFindXmlBody.toRequestBody(null))
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful || response.code == 207) {
                        Result.success(true)
                    } else {
                        Result.failure(Exception("HTTP Error: ${response.code} ${response.message}"))
                    }
                }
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
                val fullUrl = buildFullUrl(server.baseUrl, remotePath)
                val request = Request.Builder()
                    .url(fullUrl)
                    .header("Authorization", Credentials.basic(server.username, password))
                    .header("Depth", depth)
                    .method("PROPFIND", propFindXmlBody.toRequestBody(null))
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful || response.code == 207) {
                        val bodyString = response.body?.string().orEmpty()
                        val list = WebDavXmlParser.parsePropFindResponse(bodyString, remotePath)
                        Result.success(list)
                    } else {
                        Result.failure(Exception("PROPFIND failed: ${response.code}"))
                    }
                }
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
        val fullUrl = buildFullUrl(server.baseUrl, remotePath)
        val requestBuilder = Request.Builder()
            .url(fullUrl)
            .header("Authorization", Credentials.basic(server.username, password))
            .get()

        if (bytesDownloaded > 0L) {
            requestBuilder.header("Range", "bytes=$bytesDownloaded-")
        }

        val response = okHttpClient.newCall(requestBuilder.build()).execute()
        if (response.code == 416) {
            response.close()
            throw RangeNotSupportedException("HTTP 416 Range Not Satisfiable")
        }
        if (!response.isSuccessful && response.code != 206) {
            response.close()
            throw IllegalStateException("Failed to download: HTTP ${response.code}")
        }
        val isPartial = (response.code == 206)
        val body = response.body ?: throw IllegalStateException("Empty response body")
        return DownloadStreamResult(response, body.byteStream(), isPartial)
    }

    private fun buildFullUrl(baseUrl: String, path: String): String {
        // 경로를 문자열로 이어 붙이면 파일명의 '?', '#', 공백 등이 URL 구조를 깨뜨린다.
        // HttpUrl 빌더로 세그먼트 단위 인코딩하며 결합한다.
        val base = baseUrl.trim().trimEnd('/')
        val parsed = base.toHttpUrlOrNull()
            ?: return base + if (path.startsWith("/")) path else "/$path"
        val builder = parsed.newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        return builder.build().toString()
    }
}

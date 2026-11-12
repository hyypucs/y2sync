package com.hyypucs.y2sync.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebDavClient @Inject constructor() {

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

    suspend fun testConnection(baseUrl: String, rootPath: String, username: String, password: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val fullUrl = buildFullUrl(baseUrl, rootPath)
                val request = Request.Builder()
                    .url(fullUrl)
                    .header("Authorization", Credentials.basic(username, password))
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

    suspend fun listResources(
        baseUrl: String,
        remotePath: String,
        username: String,
        password: String,
        depth: String = "1"
    ): Result<List<WebDavResource>> {
        return withContext(Dispatchers.IO) {
            try {
                val fullUrl = buildFullUrl(baseUrl, remotePath)
                val request = Request.Builder()
                    .url(fullUrl)
                    .header("Authorization", Credentials.basic(username, password))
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

    /**
     * HTTP Range 헤더를 지원하여 이어받기(Resume)가 가능한 다운로드 스트림을 오픈합니다.
     * @param bytesDownloaded 이미 다운로드받은 바이트 수 (0 이상이면 bytes=bytesDownloaded- 요청)
     */
    fun openDownloadStream(
        baseUrl: String,
        remotePath: String,
        username: String,
        password: String,
        bytesDownloaded: Long = 0L
    ): Pair<Response, InputStream> {
        val fullUrl = buildFullUrl(baseUrl, remotePath)
        val requestBuilder = Request.Builder()
            .url(fullUrl)
            .header("Authorization", Credentials.basic(username, password))
            .get()

        if (bytesDownloaded > 0L) {
            requestBuilder.header("Range", "bytes=$bytesDownloaded-")
        }

        val response = okHttpClient.newCall(requestBuilder.build()).execute()
        // 200 OK (전체) 또는 206 Partial Content (이어받기) 확인
        if (!response.isSuccessful && response.code != 206) {
            response.close()
            throw IllegalStateException("Failed to download: HTTP ${response.code}")
        }
        val body = response.body ?: throw IllegalStateException("Empty response body")
        return Pair(response, body.byteStream())
    }

    fun buildFullUrl(baseUrl: String, path: String): String {
        val base = baseUrl.trimEnd('/')
        val rel = if (path.startsWith("/")) path else "/$path"
        return "$base$rel"
    }
}

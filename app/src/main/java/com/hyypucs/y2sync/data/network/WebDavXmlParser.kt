package com.hyypucs.y2sync.data.network

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.StringReader

object WebDavXmlParser {

    fun parsePropFindResponse(xmlString: String, baseRequestPath: String): List<WebDavResource> {
        val result = mutableListOf<WebDavResource>()
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xmlString))

        var eventType = parser.eventType
        var currentHref: String? = null
        var isCollection = false
        var contentLength: Long = 0L
        var lastModified: String? = null

        // 기준 경로도 href와 동일한 디코딩·정규화를 거쳐야 루트 폴더 제외 비교가 어긋나지 않음
        val normalizedBasePath = normalizePath(decodeAndNormalizeHref(baseRequestPath))

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "response" -> {
                            currentHref = null
                            isCollection = false
                            contentLength = 0L
                            lastModified = null
                        }
                        "href" -> {
                            val rawHref = parser.nextText()
                            currentHref = decodeAndNormalizeHref(rawHref)
                        }
                        "collection" -> {
                            isCollection = true
                        }
                        "getcontentlength" -> {
                            val text = parser.nextText()
                            contentLength = text.trim().toLongOrNull() ?: 0L
                        }
                        "getlastmodified" -> {
                            lastModified = parser.nextText().trim()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.lowercase() == "response") {
                        currentHref?.let { href ->
                            // 요청한 기준 루트 폴더 자체는 자식 목록에서 제외
                            if (normalizePath(href) != normalizedBasePath && href.isNotEmpty()) {
                                val name = extractResourceName(href)
                                result.add(
                                    WebDavResource(
                                        name = name,
                                        path = href,
                                        isDirectory = isCollection,
                                        contentLength = contentLength,
                                        lastModified = lastModified
                                    )
                                )
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return result
    }

    private fun decodeAndNormalizeHref(rawHref: String): String {
        return try {
            val decoded = percentDecode(rawHref)
            if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                val uri = java.net.URI(decoded)
                uri.path ?: decoded
            } else {
                decoded
            }
        } catch (_: Exception) {
            rawHref
        }
    }

    /**
     * 경로 전용 퍼센트 디코딩. URLDecoder는 폼(application/x-www-form-urlencoded)용이라
     * 경로의 '+'를 공백으로 바꿔 버리므로 파일명에 '+'가 있으면 경로가 오염된다.
     * 여기서는 %XX만 디코딩하고 '+'는 그대로 유지한다.
     */
    private fun percentDecode(value: String): String {
        if (!value.contains('%')) return value
        val out = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 <= value.length - 1) {
                val hex = value.substring(i + 1, i + 3)
                val byte = hex.toIntOrNull(16)
                if (byte != null) {
                    out.write(byte)
                    i += 3
                    continue
                }
            }
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun normalizePath(path: String): String {
        var p = path.trim()
        if (p.endsWith("/")) {
            p = p.substring(0, p.length - 1)
        }
        return p
    }

    private fun extractResourceName(path: String): String {
        val trimmed = path.trimEnd('/')
        val lastSlash = trimmed.lastIndexOf('/')
        return if (lastSlash != -1 && lastSlash < trimmed.length - 1) {
            trimmed.substring(lastSlash + 1)
        } else {
            trimmed
        }
    }
}

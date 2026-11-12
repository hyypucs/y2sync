package com.hyypucs.y2sync.data.network

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URLDecoder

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

        val normalizedBasePath = normalizePath(baseRequestPath)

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
            val decoded = URLDecoder.decode(rawHref, "UTF-8")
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

package com.hyypucs.y2sync.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavXmlParserTest {

    @Test
    fun parsePropFindResponse_parsesFilesAndFoldersCorrectly() {
        val sampleXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
                <D:response>
                    <D:href>/remote.php/webdav/media/</D:href>
                    <D:propstat>
                        <D:prop>
                            <D:resourcetype><D:collection/></D:resourcetype>
                        </D:prop>
                        <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                </D:response>
                <D:response>
                    <D:href>/remote.php/webdav/media/subfolder/</D:href>
                    <D:propstat>
                        <D:prop>
                            <D:resourcetype><D:collection/></D:resourcetype>
                        </D:prop>
                        <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                </D:response>
                <D:response>
                    <D:href>/remote.php/webdav/media/sample_video.mp4</D:href>
                    <D:propstat>
                        <D:prop>
                            <D:resourcetype/>
                            <D:getcontentlength>10485760</D:getcontentlength>
                        </D:prop>
                        <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                </D:response>
            </D:multistatus>
        """.trimIndent()

        val list = WebDavXmlParser.parsePropFindResponse(sampleXml, "/remote.php/webdav/media/")

        assertEquals(2, list.size)

        val folder = list.find { it.name == "subfolder" }
        val file = list.find { it.name == "sample_video.mp4" }

        assertTrue(folder != null && folder.isDirectory)
        assertTrue(file != null && !file.isDirectory)
        assertEquals(10485760L, file?.contentLength)
    }

    @Test
    fun parsePropFindResponse_preservesPlusSignInFileNames() {
        // 경로의 '+'는 공백이 아니다. URLDecoder(폼 디코딩)를 쓰면 깨지는 케이스.
        val sampleXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
                <D:response>
                    <D:href>/media/</D:href>
                    <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
                </D:response>
                <D:response>
                    <D:href>/media/2024+trip.jpg</D:href>
                    <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>100</D:getcontentlength></D:prop></D:propstat>
                </D:response>
                <D:response>
                    <D:href>/media/my%20photo.jpg</D:href>
                    <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>200</D:getcontentlength></D:prop></D:propstat>
                </D:response>
            </D:multistatus>
        """.trimIndent()

        val list = WebDavXmlParser.parsePropFindResponse(sampleXml, "/media/")

        assertEquals(2, list.size)
        assertTrue(list.any { it.name == "2024+trip.jpg" && it.path == "/media/2024+trip.jpg" })
        assertTrue(list.any { it.name == "my photo.jpg" && it.path == "/media/my photo.jpg" })
    }
}

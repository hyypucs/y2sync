package com.hyypucs.y2sync.data.network

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class EncodingUtilsTest {

    @Test
    fun sanitizeFileName_restoresUtf8Mojibake() {
        val original = "가나다라마바사_테스트.jpg"
        val rawBytes = original.toByteArray(StandardCharsets.UTF_8)
        val mojibake = String(rawBytes, StandardCharsets.ISO_8859_1)

        val restored = EncodingUtils.sanitizeFileName(mojibake)
        assertEquals(original, restored)
    }

    @Test
    fun sanitizeFileName_restoresEucKrMojibake() {
        val original = "가나다_테스트.mp4"
        val rawBytes = original.toByteArray(java.nio.charset.Charset.forName("EUC-KR"))
        val mojibake = String(rawBytes, StandardCharsets.ISO_8859_1)

        val restored = EncodingUtils.sanitizeFileName(mojibake)
        assertEquals(original, restored)
    }

    @Test
    fun sanitizeFileName_preservesNormalFilename() {
        val normal = "normal_photo_123.jpg"
        assertEquals(normal, EncodingUtils.sanitizeFileName(normal))

        val normalKorean = "정상한글_사진.jpg"
        assertEquals(normalKorean, EncodingUtils.sanitizeFileName(normalKorean))
    }
}

package com.hyypucs.y2sync.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteTimeParserTest {

    private val expected = 1_731_634_200_000L // 2024-11-15T01:30:00Z

    @Test
    fun epochSeconds() = assertEquals(expected, RemoteTimeParser.parseRemoteLastModified("1731634200"))

    @Test
    fun epochMillis() = assertEquals(expected, RemoteTimeParser.parseRemoteLastModified("1731634200000"))

    @Test
    fun rfc1123Gmt() = assertEquals(expected, RemoteTimeParser.parseRemoteLastModified("Fri, 15 Nov 2024 01:30:00 GMT"))

    @Test
    fun isoZulu() = assertEquals(expected, RemoteTimeParser.parseRemoteLastModified("2024-11-15T01:30:00Z"))

    @Test
    fun isoWithOffset() = assertEquals(expected, RemoteTimeParser.parseRemoteLastModified("2024-11-15T10:30:00+09:00"))

    @Test
    fun blankOrGarbage() {
        assertNull(RemoteTimeParser.parseRemoteLastModified(""))
        assertNull(RemoteTimeParser.parseRemoteLastModified("not a date"))
    }
}

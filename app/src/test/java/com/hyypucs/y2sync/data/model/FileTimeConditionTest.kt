package com.hyypucs.y2sync.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTimeConditionTest {

    // 2024-11-15T01:30:00Z (RemoteTimeParserTest와 동일한 기준 시각)
    private val t0 = 1_731_634_200_000L
    private val before = t0 - 1L
    private val after = t0 + 1L

    @Test
    fun parseBlankIsAny() {
        assertEquals(FileTimeCondition(), FileTimeCondition.parse(""))
        assertEquals(FileTimeCondition(), FileTimeCondition.parse(null))
        assertEquals(FileTimeCondition(), FileTimeCondition.parse("   "))
    }

    @Test
    fun parseUnknownIsAny() {
        assertEquals(FileTimeCondition(), FileTimeCondition.parse("GARBAGE"))
        assertEquals(FileTimeCondition(), FileTimeCondition.parse("FROM:not-a-number"))
        assertEquals(FileTimeCondition(), FileTimeCondition.parse("BETWEEN:100"))
    }

    @Test
    fun serializeRoundTrip() {
        val cases = listOf(
            FileTimeCondition(),
            FileTimeCondition(FileTimeMode.FROM, fromMillis = t0),
            FileTimeCondition(FileTimeMode.TO, toMillis = t0),
            FileTimeCondition(FileTimeMode.BETWEEN, t0, t0 + 3_600_000L)
        )
        for (c in cases) {
            assertEquals(c, FileTimeCondition.parse(c.serialize()))
        }
        assertEquals("", FileTimeCondition().serialize())
        assertEquals("FROM:$t0", FileTimeCondition(FileTimeMode.FROM, fromMillis = t0).serialize())
        assertEquals("TO:$t0", FileTimeCondition(FileTimeMode.TO, toMillis = t0).serialize())
        assertEquals(
            "BETWEEN:$t0:${t0 + 3_600_000L}",
            FileTimeCondition(FileTimeMode.BETWEEN, t0, t0 + 3_600_000L).serialize()
        )
    }

    @Test
    fun parseInvertedBetweenIsNormalizedBySwap() {
        val parsed = FileTimeCondition.parse("BETWEEN:${t0 + 3_600_000L}:$t0")
        assertEquals(FileTimeCondition(FileTimeMode.BETWEEN, t0, t0 + 3_600_000L), parsed)
    }

    @Test
    fun anyMatchesEverythingIncludingUnknownTime() {
        val cond = FileTimeCondition()
        assertTrue(cond.matches(null))
        assertTrue(cond.matches(before))
        assertTrue(cond.matches(t0))
        assertTrue(cond.matches(after))
    }

    @Test
    fun unknownTimeIsExcludedWhenConditionIsSet() {
        assertFalse(FileTimeCondition(FileTimeMode.FROM, fromMillis = t0).matches(null))
        assertFalse(FileTimeCondition(FileTimeMode.TO, toMillis = t0).matches(null))
        assertFalse(FileTimeCondition(FileTimeMode.BETWEEN, t0, t0 + 3_600_000L).matches(null))
    }

    @Test
    fun fromIsInclusive() {
        val cond = FileTimeCondition(FileTimeMode.FROM, fromMillis = t0)
        assertFalse(cond.matches(before))
        assertTrue(cond.matches(t0))
        assertTrue(cond.matches(after))
    }

    @Test
    fun toIsInclusive() {
        val cond = FileTimeCondition(FileTimeMode.TO, toMillis = t0)
        assertTrue(cond.matches(before))
        assertTrue(cond.matches(t0))
        assertFalse(cond.matches(after))
    }

    @Test
    fun betweenIsInclusiveOnBothEnds() {
        val end = t0 + 3_600_000L
        val cond = FileTimeCondition(FileTimeMode.BETWEEN, t0, end)
        assertFalse(cond.matches(before))
        assertTrue(cond.matches(t0))
        assertTrue(cond.matches(t0 + 1_800_000L))
        assertTrue(cond.matches(end))
        assertFalse(cond.matches(end + 1L))
    }

    @Test
    fun describeAnyHasNoDate() {
        assertEquals("파일 시간: 상관없음", FileTimeCondition().describe())
    }
}

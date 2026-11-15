package com.hyypucs.y2sync.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncPathHelperTest {

    @Test
    fun relativeDirectory_underRoot() {
        assertEquals("2024/trip", SyncPathHelper.calculateRelativeDirectory("/Photos", "/Photos/2024/trip/img.jpg"))
    }

    @Test
    fun relativeDirectory_fileDirectlyInRoot_isEmpty() {
        assertEquals("", SyncPathHelper.calculateRelativeDirectory("/Photos/", "/Photos/img.jpg"))
    }

    @Test
    fun relativeDirectory_siblingWithSamePrefix_isNotTruncated() {
        // 이전 구현은 "/Photos" 잡에서 "/Photos2/x/a.jpg"를 "2/x"로 잘못 계산했다.
        assertEquals("Photos2/x", SyncPathHelper.calculateRelativeDirectory("/Photos", "/Photos2/x/a.jpg"))
    }

    @Test
    fun relativeDirectory_dropsDotDotSegments() {
        assertEquals("a/b", SyncPathHelper.calculateRelativeDirectory("/Photos", "/Photos/a/../../b/img.jpg"))
    }

    @Test
    fun relativeDirectory_backslashes() {
        assertEquals("2024", SyncPathHelper.calculateRelativeDirectory("\\Photos", "\\Photos\\2024\\img.jpg"))
    }

    @Test
    fun mediaStoreSubfolder_combinesBaseAndRelative() {
        assertEquals("y2sync/2024/trip", SyncPathHelper.resolveMediaStoreSubfolder("y2sync", "/Photos", "/Photos/2024/trip/a.jpg"))
    }

    @Test
    fun mediaStoreSubfolder_blankBaseDefaults() {
        assertEquals("y2sync", SyncPathHelper.resolveMediaStoreSubfolder("  ", "/Photos", "/Photos/a.jpg"))
    }

    @Test
    fun mediaStoreSubfolder_baseCannotEscape() {
        assertEquals("y2sync", SyncPathHelper.resolveMediaStoreSubfolder("../..", "/Photos", "/Photos/a.jpg"))
    }
}

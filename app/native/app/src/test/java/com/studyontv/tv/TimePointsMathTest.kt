package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimePointsMathTest {
    @Test
    fun parsesValidClockStringsAndFormatsLabels() {
        assertEquals(0, TimePointsMath.minutes("00:00"))
        assertEquals(19 * 60 + 15, TimePointsMath.minutes("19:15"))
        assertEquals(23 * 60 + 59, TimePointsMath.minutes("23:59"))
        assertNull(TimePointsMath.minutes(null))
        assertNull(TimePointsMath.minutes("24:00"))
        assertNull(TimePointsMath.minutes("9:00"))
        assertNull(TimePointsMath.minutes("12:60"))
        assertEquals("09:05", TimePointsMath.label(9 * 60 + 5))
    }

    @Test
    fun sameDayWindowIsLeftClosedRightOpen() {
        val start = TimePointsMath.minutes("19:00")!!
        val end = TimePointsMath.minutes("20:15")!!
        val days = setOf(2) // Thứ Tư (0=Thứ Hai .. 6=Chủ Nhật)

        assertFalse(TimePointsMath.hits(days, start, end, 2, TimePointsMath.minutes("18:59")!!))
        assertTrue(TimePointsMath.hits(days, start, end, 2, TimePointsMath.minutes("19:00")!!))
        assertTrue(TimePointsMath.hits(days, start, end, 2, TimePointsMath.minutes("20:14")!!))
        assertFalse(TimePointsMath.hits(days, start, end, 2, TimePointsMath.minutes("20:15")!!))
        assertFalse(TimePointsMath.hits(days, start, end, 3, TimePointsMath.minutes("19:30")!!))
        // Khung giờ rỗng (start == end) không bao giờ khớp
        assertFalse(TimePointsMath.hits(days, start, start, 2, start))
    }

    @Test
    fun crossMidnightWindowExtendsIntoFollowingMorningOnly() {
        val start = TimePointsMath.minutes("23:30")!!
        val end = TimePointsMath.minutes("00:30")!!
        val fridayAndSunday = setOf(4, 6) // Thứ Sáu, Chủ Nhật

        // Tối Thứ Sáu 23:30 khớp, rạng sáng Thứ Sáu 00:15 không khớp (Thứ Năm không nằm trong tập hợp)
        assertTrue(TimePointsMath.hits(fridayAndSunday, start, end, 4, TimePointsMath.minutes("23:30")!!))
        assertFalse(TimePointsMath.hits(fridayAndSunday, start, end, 4, TimePointsMath.minutes("00:15")!!))

        // Lịch Thứ Sáu kéo dài sang rạng sáng Thứ Bảy 00:00–00:29, kết thúc lúc 00:30; tối Thứ Bảy 23:45 không khớp
        assertTrue(TimePointsMath.hits(fridayAndSunday, start, end, 5, TimePointsMath.minutes("00:00")!!))
        assertTrue(TimePointsMath.hits(fridayAndSunday, start, end, 5, TimePointsMath.minutes("00:29")!!))
        assertFalse(TimePointsMath.hits(fridayAndSunday, start, end, 5, TimePointsMath.minutes("00:30")!!))
        assertFalse(TimePointsMath.hits(fridayAndSunday, start, end, 5, TimePointsMath.minutes("23:45")!!))

        // Chủ Nhật (day=6) qua nửa đêm nối sang rạng sáng Thứ Hai (day=0)
        assertTrue(TimePointsMath.hits(fridayAndSunday, start, end, 0, TimePointsMath.minutes("00:10")!!))
        assertFalse(TimePointsMath.hits(fridayAndSunday, start, end, 0, TimePointsMath.minutes("23:50")!!))
    }
}

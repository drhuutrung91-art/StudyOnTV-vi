package com.studyontv.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningBedtimeTest {
    @Test
    fun overnightBedtimeRangeMatchesEveningAndEarlyMorning() {
        val start = TimePointsMath.minutes("21:00")!!
        val end = TimePointsMath.minutes("06:00")!!
        assertTrue(TimePointsMath.inRange(start, end, 21 * 60))
        assertTrue(TimePointsMath.inRange(start, end, 23 * 60 + 30))
        assertTrue(TimePointsMath.inRange(start, end, 5 * 60 + 59))
        assertFalse(TimePointsMath.inRange(start, end, 6 * 60))
        assertFalse(TimePointsMath.inRange(start, end, 20 * 60 + 59))
    }

    @Test
    fun defaultConfigHasBedtimeDefaults() {
        val cfg = defaultConfigJson()
        assertFalse(cfg.getBoolean("bedtimeEnabled"))
        assertTrue(cfg.getString("bedtimeStart") == "21:00")
        assertTrue(cfg.getString("bedtimeEnd") == "06:00")
    }
}

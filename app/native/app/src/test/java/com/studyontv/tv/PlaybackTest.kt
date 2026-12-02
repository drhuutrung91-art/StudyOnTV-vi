package com.studyontv.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {

    @Test
    fun doesNotFalseTriggerOnColdStartBeforeHysteresisWindow() {
        // Trong 3 giây đầu khi khởi động nguội không phát media và chưa từng ghi nhận phát (lastActiveAt = -1L), phải trả về false
        assertFalse(Playback.isActiveWithHysteresis(playing = false, now = 1_500L, lastActiveAt = -1L))
        assertFalse(Playback.isActiveWithHysteresis(playing = false, now = 0L, lastActiveAt = -1L))
    }

    @Test
    fun respectsHysteresisWindowAfterPlaybackStops() {
        val playedAt = 10_000L
        assertTrue(Playback.isActiveWithHysteresis(playing = true, now = playedAt, lastActiveAt = playedAt))
        // Giữ trễ true trong vòng 3 giây sau khi dừng
        assertTrue(Playback.isActiveWithHysteresis(playing = false, now = playedAt + Playback.HYSTERESIS_MS - 1L, lastActiveAt = playedAt))
        // Đạt hoặc vượt quá 3 giây thì trả về false
        assertFalse(Playback.isActiveWithHysteresis(playing = false, now = playedAt + Playback.HYSTERESIS_MS, lastActiveAt = playedAt))
    }
}

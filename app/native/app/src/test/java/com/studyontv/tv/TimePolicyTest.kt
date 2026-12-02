package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimePolicyTest {

    @Test
    fun clearsCorruptedDeadlineJsonAndReturnsZero() {
        var cleared = false
        val left1 = TimePolicy.resolveLeft(
            raw = "{truncated",
            currentBoot = 1,
            elapsed = 10_000L,
            nowWall = 1_700_000_000_000L,
            onCorrupted = { cleared = true }
        )
        assertEquals(0L, left1)
        assertTrue(cleared)

        var clearedAgain = false
        val left2 = TimePolicy.resolveLeft(
            raw = "",
            currentBoot = 1,
            elapsed = 11_000L,
            nowWall = 1_700_000_001_000L,
            onCorrupted = { clearedAgain = true }
        )
        assertEquals(0L, left2)
        assertFalse(clearedAgain)
    }

    @Test
    fun preservesValidMonotonicAndWallClockDeadlines() {
        val raw = JSONObject()
            .put("boot", 3)
            .put("atElapsed", 5_000L)
            .put("untilElapsed", 65_000L)
            .put("until", 1_700_000_060_000L)
            .toString()

        // Cùng lần khởi động dùng đồng hồ đơn điệu
        assertEquals(
            50_000L,
            TimePolicy.resolveLeft(raw, currentBoot = 3, elapsed = 15_000L, nowWall = 1_700_000_999_000L)
        )
        // Sau khi khởi động lại (boot đổi) dùng đồng hồ tường
        assertEquals(
            45_000L,
            TimePolicy.resolveLeft(raw, currentBoot = 4, elapsed = 2_000L, nowWall = 1_700_000_015_000L)
        )
    }

    @Test
    fun negativeBootCountAlwaysUsesWallClockAcrossRebootAndMidnight() {
        // Android 5/6 không có BOOT_COUNT, boot luôn = -1; mở khóa 30 phút sau 6 giờ bật máy tối qua, hôm sau khởi động lại elapsedRealtime về 0
        val unlockWall = 1_763_800_000_000L
        val record = JSONObject()
            .put("mode", "unlock")
            .put("boot", -1)
            .put("atElapsed", 21_600_000L)
            .put("untilElapsed", 23_400_000L)
            .put("until", unlockWall + 1_800_000L)

        // Sau khi khởi động lại dù elapsed mới 10 phút (< untilElapsed hôm qua), nhưng đồng hồ tường đã sang ngày mới nên phải hết hạn ngay
        val nextDayWall = unlockWall + 12 * 3_600_000L
        assertTrue(
            computeRemoteOverrideLeftMs(record, currentBoot = -1, elapsed = 600_000L, nowWall = nextDayWall) < 0L
        )
        assertEquals(
            0L,
            TimePolicy.resolveLeft(record.toString(), currentBoot = -1, elapsed = 600_000L, nowWall = nextDayWall)
        )

        // Dù sau khởi động lại elapsed vượt quá atElapsed hôm qua (vd hôm qua bật 1 phút đã đặt nghỉ), boot == -1 vẫn phải dùng đồng hồ tường
        val earlyRecord = JSONObject()
            .put("boot", -1)
            .put("atElapsed", 60_000L)
            .put("untilElapsed", 660_000L)
            .put("until", unlockWall + 600_000L)
        assertEquals(
            0L,
            TimePolicy.resolveLeft(earlyRecord.toString(), currentBoot = -1, elapsed = 120_000L, nowWall = nextDayWall)
        )

        // Khi chưa tới mốc đồng hồ tường vẫn trả về đúng thời lượng còn lại
        assertEquals(
            600_000L,
            computeRemoteOverrideLeftMs(record, currentBoot = -1, elapsed = 22_200_000L, nowWall = unlockWall + 1_200_000L)
        )
    }

    @Test
    fun stuckBootCountAfterRebootFallsBackToWallClockWhenElapsedRegresses() {
        // Một số firmware sau khởi động lại boot_count kẹt ở 0 không tăng; elapsed < atElapsed chứng tỏ đã khởi động lại, phải chuyển sang đồng hồ tường
        val unlockWall = 1_763_800_000_000L
        val record = JSONObject()
            .put("boot", 0)
            .put("atElapsed", 500_000L)
            .put("untilElapsed", 2_300_000L)
            .put("until", unlockWall + 1_800_000L)

        assertTrue(
            computeRemoteOverrideLeftMs(record, currentBoot = 0, elapsed = 30_000L, nowWall = unlockWall + 3_600_000L) < 0L
        )
        assertEquals(
            0L,
            TimePolicy.resolveLeft(record.toString(), currentBoot = 0, elapsed = 30_000L, nowWall = unlockWall + 3_600_000L)
        )
    }

    @Test
    fun untilShutdownExpiresOnTvStandbyAndDeepSleepButStaysAliveOnMobileScreenOff() {
        val tvRecord = JSONObject()
            .put("mode", "unlock")
            .put("untilShutdown", true)
            .put("boot", 41)
            .put("atElapsed", 100_000L)
            .put("standbyEnds", true)
            .put("sleepSeq", 3L)
            .put("atDeepSleepMs", 12_000L)

        // TV đang sáng màn hình xem (kể cả khởi động lại app, sai số ±10ms) giữ nguyên mở khóa
        assertFalse(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 150_000L, currentSleepSeq = 3L, currentDeepSleepMs = 11_990L))
        assertFalse(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 150_000L, currentSleepSeq = 3L, currentDeepSleepMs = 12_500L))
        // TV tắt màn hình bằng remote / tắt nguồn giả (sleepSeq tăng dù boot_count không đổi) phải khôi phục quy tắc ngay
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 155_000L, currentSleepSeq = 4L, currentDeepSleepMs = 12_000L))
        // Tiến trình bị giết lúc TV tắt màn hình lỡ broadcast, nhưng trải qua ngủ sâu STR >= 2s (elapsed - uptime tăng) vẫn phải khôi phục quy tắc
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 160_000L, currentSleepSeq = 3L, currentDeepSleepMs = 14_000L))
        // TV khởi động nguội thật sự (boot_count tăng hoặc elapsed lùi) cũng khôi phục quy tắc
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 42, elapsed = 15_000L, currentSleepSeq = 3L, currentDeepSleepMs = 0L))
        assertTrue(isUntilShutdownExpired(tvRecord, currentBoot = 41, elapsed = 50_000L, currentSleepSeq = 3L, currentDeepSleepMs = 12_000L))

        val mobileRecord = JSONObject()
            .put("mode", "unlock")
            .put("untilShutdown", true)
            .put("boot", 41)
            .put("atElapsed", 100_000L)
            .put("standbyEnds", false)
            .put("sleepSeq", 3L)
            .put("atDeepSleepMs", 12_000L)

        // Điện thoại / máy tính bảng khóa màn hình thường hoặc ngủ sâu vẫn giữ mở khóa, chỉ tắt máy / khởi động lại thật mới khôi phục quy tắc
        assertFalse(isUntilShutdownExpired(mobileRecord, currentBoot = 41, elapsed = 300_000L, currentSleepSeq = 9L, currentDeepSleepMs = 90_000L))
        assertTrue(isUntilShutdownExpired(mobileRecord, currentBoot = 42, elapsed = 10_000L, currentSleepSeq = 9L, currentDeepSleepMs = 0L))
    }
}

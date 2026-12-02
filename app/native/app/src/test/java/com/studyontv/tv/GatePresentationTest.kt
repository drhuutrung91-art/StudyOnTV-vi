package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatePresentationTest {

    @Test
    fun fullscreenDecisionWaitsDuringCooldownWithoutOverlayBreakthrough() {
        val t0 = 10_000L
        // Lần kích hoạt đầu tiên (lastFullscreenAt == 0) mở ngay trang học toàn màn hình
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0,
                lastGateAt = 0L,
                lastFullscreenAt = 0L
            )
        )
        // T0 + 2s: đã vượt VISIBLE_RETRY_MS (1.8s) nhưng vẫn trong thời gian chờ FULLSCREEN_COOLDOWN_MS (5s), cấm lọt xuống cửa sổ nổi
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + 2_000L,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
        // Đúng mốc 5s vẫn còn trong thời gian chờ
        assertEquals(
            GatePresentation.FullscreenDecision.WAIT_COOLDOWN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + GatePresentation.FULLSCREEN_COOLDOWN_MS,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
        // Sau 5s cho phép mở lại trang học toàn màn hình
        assertEquals(
            GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = true,
                now = t0 + GatePresentation.FULLSCREEN_COOLDOWN_MS + 1L,
                lastGateAt = t0,
                lastFullscreenAt = t0
            )
        )
    }

    @Test
    fun fullscreenDecisionUsesOverlayWhenNotPreferredOrNotShowing() {
        assertEquals(
            GatePresentation.FullscreenDecision.USE_OVERLAY,
            GatePresentation.fullscreenDecision(
                preferFullscreen = false,
                shouldShow = true,
                now = 20_000L,
                lastGateAt = 10_000L,
                lastFullscreenAt = 10_000L
            )
        )
        assertEquals(
            GatePresentation.FullscreenDecision.USE_OVERLAY,
            GatePresentation.fullscreenDecision(
                preferFullscreen = true,
                shouldShow = false,
                now = 20_000L,
                lastGateAt = 10_000L,
                lastFullscreenAt = 10_000L
            )
        )
    }

    @Test
    fun destroyMuteReleaseClearsAllOnlyWhenNoLearningActivity() {
        assertTrue(GatePresentation.shouldReleaseAllMuteOnDestroy(hasLearningActivity = false))
        assertFalse(GatePresentation.shouldReleaseAllMuteOnDestroy(hasLearningActivity = true))
    }

    @Test
    fun fullscreenLaunchBlockedDuringPowerExitGraceOrShutdown() {
        val t0 = 50_000L
        val exitUntil = t0 + GatePresentation.POWER_EXIT_GRACE_MS
        // Trạng thái bình thường cho phép mở
        assertTrue(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = t0, powerExitUntil = 0L))
        // Trong thời gian ân hạn thoát bằng phím nguồn không cho mở lại
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = t0 + 1_000L, powerExitUntil = exitUntil))
        // Sau thời gian ân hạn cho phép mở lại
        assertTrue(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = false, now = exitUntil, powerExitUntil = exitUntil))
        // Khi nhận broadcast tắt máy hoặc không tương tác / tắt màn hình thì cấm hoàn toàn
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = true, shuttingDown = true, now = exitUntil + 1_000L, powerExitUntil = 0L))
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = false, screenOn = true, shuttingDown = false, now = t0, powerExitUntil = 0L))
        assertFalse(GatePresentation.fullscreenLaunchAllowed(interactive = true, screenOn = false, shuttingDown = false, now = t0, powerExitUntil = 0L))
    }

    @Test
    fun overlayPermissionAlertActionTracksRevokeAndRecovery() {
        // Lần đầu chưa cấp quyền không báo nhầm
        assertEquals(
            GatePresentation.OverlayAlertAction.NONE,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = false, nowGranted = false)
        )
        // Đã từng cấp quyền nhưng bị thu hồi khi đang chạy -> gửi thông báo cảnh báo 1003
        assertEquals(
            GatePresentation.OverlayAlertAction.NOTIFY_REVOKED,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = true, nowGranted = false)
        )
        // Cấp quyền lại -> hủy thông báo cảnh báo cũ 1003
        assertEquals(
            GatePresentation.OverlayAlertAction.CANCEL_ALERT,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = true, wasGranted = false, nowGranted = true)
        )
        // Tắt giám sát tổng -> hủy cảnh báo, không báo nhầm
        assertEquals(
            GatePresentation.OverlayAlertAction.CANCEL_ALERT,
            GatePresentation.overlayPermissionAlertAction(supervisionEnabled = false, wasGranted = true, nowGranted = false)
        )
    }
}

package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardSyncTest {

    @Test
    fun allowsImmediateRebindOnColdStartBeforeCooldown() {
        // Giây thứ 5 sau khởi động, chưa rebind (lastRebindAt = -1L), phải cho phép rebind ngay lập tức
        assertTrue(GuardSync.canRebind(lastRebindAt = -1L, now = 5_000L))
    }

    @Test
    fun enforcesCooldownAfterRebind() {
        val t0 = 30_000L
        assertFalse(GuardSync.canRebind(lastRebindAt = t0, now = t0 + 1_000L))
        assertFalse(GuardSync.canRebind(lastRebindAt = t0, now = t0 + GuardSync.REBIND_COOLDOWN_MS))
        assertTrue(GuardSync.canRebind(lastRebindAt = t0, now = t0 + GuardSync.REBIND_COOLDOWN_MS + 1L))
    }

    @Test
    fun detectsMissingServiceInEnabledList() {
        val me = "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService"
        assertTrue(GuardSync.needsHeal("", me))
        assertTrue(GuardSync.needsHeal("com.other/.Svc", me))
        assertFalse(GuardSync.needsHeal("com.other/.Svc:$me", me))
        assertFalse(GuardSync.needsHeal("com.other/.Svc:${me.uppercase()}", me))
        assertFalse(GuardSync.needsHeal("com.studyontv.tv/.WatchAccessibilityService", me))
        assertFalse(GuardSync.needsHeal("com.studyontv.tv/.WatchAccessibilityService:com.other/.Svc", me))
        assertEquals(
            "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService",
            GuardSync.normalizeComponent("com.studyontv.tv/.WatchAccessibilityService")
        )
    }

    @Test
    fun circuitBreakerStopsSecureWritesAfterSystemDenial() {
        assertTrue(GuardSync.canAttemptSecureWrite(hasPermission = true, deniedBySystem = false))
        assertFalse(GuardSync.canAttemptSecureWrite(hasPermission = false, deniedBySystem = false))
        assertFalse(GuardSync.canAttemptSecureWrite(hasPermission = true, deniedBySystem = true))
    }

    @Test
    fun adbHealRunsOnlyWhenOptedInPermittedAndDisabled() {
        assertFalse(GuardSync.shouldHealAdb(enabled = false, hasPermission = true, currentAdbEnabled = 0))
        assertFalse(GuardSync.shouldHealAdb(enabled = true, hasPermission = false, currentAdbEnabled = 0))
        assertFalse(GuardSync.shouldHealAdb(enabled = true, hasPermission = true, currentAdbEnabled = 1))
        assertTrue(GuardSync.shouldHealAdb(enabled = true, hasPermission = true, currentAdbEnabled = 0))

        assertFalse(GuardSync.shouldDisableAdbTimeout(enabled = false, hasPermission = true, currentTimeoutMs = 604_800_000L))
        assertFalse(GuardSync.shouldDisableAdbTimeout(enabled = true, hasPermission = false, currentTimeoutMs = 604_800_000L))
        assertFalse(GuardSync.shouldDisableAdbTimeout(enabled = true, hasPermission = true, currentTimeoutMs = 0L))
        assertTrue(GuardSync.shouldDisableAdbTimeout(enabled = true, hasPermission = true, currentTimeoutMs = -1L))
        assertTrue(GuardSync.shouldDisableAdbTimeout(enabled = true, hasPermission = true, currentTimeoutMs = 604_800_000L))
    }
}

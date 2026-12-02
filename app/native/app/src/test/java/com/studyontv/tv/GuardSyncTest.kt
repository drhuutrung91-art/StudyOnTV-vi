package com.studyontv.tv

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
}

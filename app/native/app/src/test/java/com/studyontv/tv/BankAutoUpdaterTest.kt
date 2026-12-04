package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankAutoUpdaterTest {
    @Test
    fun shouldSyncRespectsLocalOnlyAndInterval() {
        val now = 1_000_000_000L
        assertFalse(BankAutoUpdater.shouldSync(localOnly = true, nowMs = now, lastCheckMs = 0L))
        assertTrue(BankAutoUpdater.shouldSync(localOnly = false, nowMs = now, lastCheckMs = 0L))
        assertFalse(BankAutoUpdater.shouldSync(localOnly = false, nowMs = now, lastCheckMs = now - 1000L))
        assertTrue(BankAutoUpdater.shouldSync(localOnly = false, nowMs = now, lastCheckMs = now - BankAutoUpdater.CHECK_INTERVAL_MS))
    }

    @Test
    fun parseBankItemsAndHashComparisonWorkCleanly() {
        val raw = """{"name":"Test","items":[{"q":"1+1=?","a":["1","2"],"k":1}]}"""
        val items = BankAutoUpdater.parseBankItems(raw)
        assertNotNull(items)
        assertEquals(1, items!!.length())
        assertNull(BankAutoUpdater.parseBankItems("not-json"))

        val h1 = BankAutoUpdater.sha256(raw)
        assertFalse(BankAutoUpdater.hasBankChanged(h1, h1))
        assertTrue(BankAutoUpdater.hasBankChanged(h1, "old-hash"))
    }
}

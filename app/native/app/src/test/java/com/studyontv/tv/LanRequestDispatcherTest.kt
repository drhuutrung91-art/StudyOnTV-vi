package com.studyontv.tv

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LanRequestDispatcherTest {
    @Test
    fun saturationRejectsImmediatelyAndShutdownClosesQueuedAndActiveConnections() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val active = Socket()
        val queued = Socket()
        val rejected = Socket()
        val dispatcher = LanRequestDispatcher(1, 1) {
            started.countDown()
            release.await()
        }
        try {
            assertTrue(dispatcher.dispatch(active))
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertTrue(dispatcher.dispatch(queued))
            assertFalse(dispatcher.dispatch(rejected))
            assertTrue(rejected.isClosed)
            dispatcher.close()
            assertTrue(active.isClosed)
            assertTrue(queued.isClosed)
            val afterStop = Socket()
            assertFalse(dispatcher.dispatch(afterStop))
            assertTrue(afterStop.isClosed)
        } finally {
            release.countDown()
            dispatcher.close()
        }
    }
}

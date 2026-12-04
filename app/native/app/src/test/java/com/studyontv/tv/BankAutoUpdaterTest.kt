package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class BankAutoUpdaterTest {
    @Test
    fun conditionalHttpOnlyReusesTheCurrentlyImportedMirrorAndFallsBackOnBadJson() {
        val raw = """{"items":[{"id":"one","q":"1+1=?","a":["1","2"],"k":1}]}"""
        val headers = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5_000 }
        val responder = FutureTask<Unit> {
            repeat(5) {
                server.accept().use { client ->
                    client.soTimeout = 5_000
                    val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val path = reader.readLine().split(' ')[1]
                    var etag = ""
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("If-None-Match:", true)) etag = line.substringAfter(':').trim()
                    }
                    if (path == "/bank") headers.add(etag)
                    val unchanged = path == "/bank" && etag == "\"v1\""
                    val body = (if (unchanged) "" else if (path == "/broken") "not-json" else raw).toByteArray(Charsets.UTF_8)
                    val status = if (unchanged) "304 Not Modified" else "200 OK"
                    val responseHeaders = "HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\nETag: \"v1\"\r\nConnection: close\r\n\r\n"
                    client.getOutputStream().apply { write(responseHeaders.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
                }
            }
        }
        val thread = Thread(responder, "bank-http-regression").apply { isDaemon = true; start() }
        try {
            val url = "http://127.0.0.1:${server.localPort}/bank"
            val cache = JSONObject()
            val first = BankAutoUpdater.fetchFirstAvailable(cache, "", listOf(url))
            assertEquals(raw, first.raw)
            assertEquals("\"v1\"", first.etag)
            val hash = BankAutoUpdater.sha256(raw)
            cache.put(url, JSONObject().put("etag", first.etag).put("hash", hash))
            assertNull(BankAutoUpdater.fetchFirstAvailable(cache, hash, listOf(url)).raw)
            assertEquals(raw, BankAutoUpdater.fetchFirstAvailable(cache, "other-mirror-content", listOf(url)).raw)
            assertEquals(listOf("", "\"v1\"", ""), headers.toList())
            assertEquals(raw, BankAutoUpdater.fetchFirstAvailable(cache, "", listOf(url.replace("/bank", "/broken"), url)).raw)
            responder.get(5, TimeUnit.SECONDS)
        } finally { server.close(); thread.join(1_000) }
    }

    @Test
    fun failedCheckRetriesBeforeTheSixHourSuccessInterval() {
        val now = 1_000_000L
        assertFalse(BankAutoUpdater.shouldSync(false, now + 59_999, now, now, 1))
        assertTrue(BankAutoUpdater.shouldSync(false, now + 60_000, now, now, 1))
        assertFalse(BankAutoUpdater.shouldSync(false, now + 119_999, now, now, 2))
        assertTrue(BankAutoUpdater.shouldSync(false, now + 120_000, now, now, 2))
        assertFalse(BankAutoUpdater.shouldSync(true, now + 120_000, now, now, 2))
        assertTrue(BankAutoUpdater.shouldSync(false, now - 1, now, now, 2))
        assertEquals(1_800_000L, BankAutoUpdater.retryDelay(30))
    }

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

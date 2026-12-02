package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException

class LanServerTest {

    @Test
    fun decodePathSegmentFollowsRfc3986AndPreservesPlus() {
        assertEquals("plain-id_1", LanServer.decodePathSegment("plain-id_1"))
        // Literal '+' must stay '+' (unlike form-urlencoded URLDecoder)
        assertEquals("math+1+2", LanServer.decodePathSegment("math+1+2"))
        assertEquals("math+1 2", LanServer.decodePathSegment("math%2B1%202"))
        // Mã hóa phần trăm UTF-8 tiếng Việt
        assertEquals("Ngữ văn 01#Kiểm tra", LanServer.decodePathSegment("Ng%E1%BB%AF%20v%C4%83n%2001%23Ki%E1%BB%83m%20tra"))
        // Chuỗi phần trăm không hợp lệ phải bị từ chối với IllegalArgumentException
        for (bad in listOf("%", "%2", "%ZZ", "abc%2G")) {
            try {
                LanServer.decodePathSegment(bad)
                fail("Expected IllegalArgumentException for '$bad'")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("Mã hóa"))
            }
        }
    }

    @Test
    fun readExactBodyThrowsEofOnTruncatedStream() {
        val payload = "{\"q\":\"Xin chào thế giới\"}".toByteArray(Charsets.UTF_8)
        assertEquals("{\"q\":\"Xin chào thế giới\"}", LanServer.readExactBody(ByteArrayInputStream(payload), payload.size))

        val truncated = payload.copyOf(payload.size - 3)
        try {
            LanServer.readExactBody(ByteArrayInputStream(truncated), payload.size)
            fail("Expected EOFException on truncated stream")
        } catch (e: EOFException) {
            assertTrue(e.message!!.contains("chưa nhận đủ"))
        }
    }
}

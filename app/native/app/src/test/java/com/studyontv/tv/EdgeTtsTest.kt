package com.studyontv.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EdgeTtsTest {
    @Test
    fun secMsGecAlignsToFiveMinuteWindow() {
        val t0 = 1_700_000_100_000L
        val t1 = 1_700_000_399_000L
        val t2 = 1_700_000_400_000L
        val gec0 = EdgeTts.secMsGec(t0)
        assertEquals("0919602B5750900A-EC9DD394F23CB5635CF62A0E8E24136DCD32B26D10C543B10082E482D7516397", gec0)
        assertEquals(gec0, EdgeTts.secMsGec(t1))
        assertNotEquals(gec0, EdgeTts.secMsGec(t2))
    }

    @Test
    fun voicesIncludeVietnameseDefaults() {
        assertTrue("vi-VN-HoaiMyNeural" in EdgeTts.VOICES)
        assertTrue("vi-VN-NamMinhNeural" in EdgeTts.VOICES)
    }

    @Test
    fun defaultVoiceMapsLanguages() {
        assertEquals("vi-VN-HoaiMyNeural", EdgeTts.defaultVoice("vi-VN"))
        assertEquals("vi-VN-HoaiMyNeural", EdgeTts.defaultVoice("vi"))
        assertEquals("zh-CN-XiaoxiaoNeural", EdgeTts.defaultVoice("zh-CN"))
        assertEquals("zh-CN-XiaoxiaoNeural", EdgeTts.defaultVoice("zh"))
        assertEquals("zh-HK-HiuGaaiNeural", EdgeTts.defaultVoice("zh-HK"))
        assertEquals("zh-HK-HiuGaaiNeural", EdgeTts.defaultVoice("yue-HK"))
        assertEquals("zh-TW-HsiaoChenNeural", EdgeTts.defaultVoice("zh-TW"))
        assertEquals("en-GB-SoniaNeural", EdgeTts.defaultVoice("en-GB"))
        assertEquals("en-US-JennyNeural", EdgeTts.defaultVoice("en-US"))
        assertEquals("vi-VN-HoaiMyNeural", EdgeTts.defaultVoice(""))
    }

    @Test
    fun escapeXmlHandlesAllSpecialCharacters() {
        assertEquals(
            "1 &lt; 2 &amp; 3 &gt; 0 &quot;ok&quot; &apos;yes&apos;",
            EdgeTts.escapeXml("1 < 2 & 3 > 0 \"ok\" 'yes'")
        )
    }

    @Test
    fun webSocketFrameEncodeDecodeCoversSmall126And127Lengths() {
        val sizes = listOf(0, 42, 125, 126, 3000, 65535, 70_000)
        for (size in sizes) {
            val payload = ByteArray(size) { i -> ((i * 31 + 7) and 0xFF).toByte() }
            for (masked in listOf(true, false)) {
                val raw = EdgeTts.encodeFrame(0x2, payload, masked = masked, fin = true)
                val decoded = EdgeTts.readFrame(ByteArrayInputStream(raw))
                assertNotNull("Decoded frame null for size=$size masked=$masked", decoded)
                assertTrue(decoded!!.fin)
                assertEquals(0x2, decoded.opcode)
                assertArrayEquals(payload, decoded.payload)
            }
        }
    }

    @Test
    fun readMessageReassemblesFragmentedFramesWithInterleavedPingAndExtractsCloseReason() {
        val part1 = "Xin chào, ".toByteArray(Charsets.UTF_8)
        val part2 = "Microsoft ".toByteArray(Charsets.UTF_8)
        val part3 = "Edge TTS!".toByteArray(Charsets.UTF_8)
        val pingPayload = byteArrayOf(9, 8, 7)

        val streamBytes = ByteArrayOutputStream().apply {
            write(EdgeTts.encodeFrame(0x1, part1, masked = false, fin = false))
            // Chèn khung điều khiển Ping giữa các phân mảnh (RFC 6455 §5.4)
            write(EdgeTts.encodeFrame(0x9, pingPayload, masked = false, fin = true))
            write(EdgeTts.encodeFrame(0x0, part2, masked = false, fin = false))
            write(EdgeTts.encodeFrame(0x0, part3, masked = false, fin = true))
            // Khung Close (code = 1008 Policy Violation, reason = "clock skew")
            val closeBody = ByteArrayOutputStream().apply {
                write((1008 ushr 8) and 0xFF)
                write(1008 and 0xFF)
                write("clock skew".toByteArray(Charsets.UTF_8))
            }.toByteArray()
            write(EdgeTts.encodeFrame(0x8, closeBody, masked = false, fin = true))
        }.toByteArray()

        val input = ByteArrayInputStream(streamBytes)
        var sawPing = false
        var closeInfo: Pair<Int?, String>? = null

        val msg = EdgeTts.readMessage(input) { control ->
            if (control.opcode == 0x9) {
                sawPing = true
                assertArrayEquals(pingPayload, control.payload)
                true
            } else if (control.opcode == 0x8) {
                closeInfo = EdgeTts.parseCloseInfo(control.payload)
                false
            } else true
        }
        assertTrue(sawPing)
        assertNotNull(msg)
        assertEquals(0x1, msg!!.opcode)
        assertEquals("Xin chào, Microsoft Edge TTS!", String(msg.payload, Charsets.UTF_8))

        val end = EdgeTts.readMessage(input) { control ->
            if (control.opcode == 0x8) {
                closeInfo = EdgeTts.parseCloseInfo(control.payload)
                false
            } else true
        }
        assertNull(end)
        assertEquals(1008 to "clock skew", closeInfo)
    }

    @Test
    fun parseHttpDateSupportsServerClockCalibration() {
        val ms = EdgeTts.parseHttpDate("Wed, 18 Nov 2026 05:30:00 GMT")
        assertNotNull(ms)
        assertEquals(1_794_979_800_000L, ms!!)
        assertNull(EdgeTts.parseHttpDate(""))
        assertNull(EdgeTts.parseHttpDate("not-a-date"))
    }

    @Test
    fun escapeXmlStripsIllegalControlCharsAndLoneSurrogatesWhilePreservingValidEmoji() {
        val loneHigh = '\uD83D'
        val loneLow = '\uDC00'
        val raw = "A\u0000B\u000BC\u000CD\t\n\r${loneHigh}E${loneLow}F📐𝜋<x>&y"
        assertEquals("ABCD\t\n\rEF📐𝜋&lt;x&gt;&amp;y", EdgeTts.escapeXml(raw))
    }

    @Test(expected = IllegalStateException::class)
    fun requireOnlineAllowedRejectsLocalOnlyMode() {
        EdgeTts.requireOnlineAllowed(localOnly = true)
    }

    @Test
    fun handshakeValidatesStatusCodeAndSecWebSocketAccept() {
        // RFC 6455 §1.3 official test vector
        val wsKey = "dGhlIHNhbXBsZSBub25jZQ=="
        val expected = "s3pPLMBiTxaQ9kYGzzhZRbK+xOo="
        assertEquals(expected, EdgeTts.expectedAccept(wsKey))
        assertEquals(101, EdgeTts.parseHttpStatusCode("HTTP/1.1 101 Switching Protocols"))
        assertEquals(403, EdgeTts.parseHttpStatusCode("HTTP/1.1 403 Forbidden"))
        assertNull(EdgeTts.parseHttpStatusCode("GARBAGE 101"))

        // Valid 101 + matching Sec-WebSocket-Accept passes
        EdgeTts.validateHandshakeResponse(
            "HTTP/1.1 101 Switching Protocols",
            mapOf("sec-websocket-accept" to expected),
            wsKey
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun handshakeRejectsMismatchedSecWebSocketAccept() {
        EdgeTts.validateHandshakeResponse(
            "HTTP/1.1 101 Switching Protocols",
            mapOf("sec-websocket-accept" to "wrong-accept"),
            "dGhlIHNhbXBsZSBub25jZQ=="
        )
    }

    @Test
    fun shouldRetryAfter403WhenCrossingFiveMinuteBoundaryEvenWithSmallSkew() {
        // tBefore = ...399s và tAfter = ...400s chỉ lệch 1s nhưng vượt ranh giới bucket 300s, phải cho phép thử lại
        val tBefore = 1_700_000_399_000L
        val tAfter = 1_700_000_400_000L
        assertTrue(EdgeTts.shouldRetryAfter403(tBefore, tAfter))
        // Cùng bucket 5 phút và độ lệch < 60s thì không lặp lại
        assertTrue(!EdgeTts.shouldRetryAfter403(1_700_000_110_000L, 1_700_000_120_000L))
        // Không có Date từ máy chủ thì không thử lại
        assertTrue(!EdgeTts.shouldRetryAfter403(tBefore, null))
    }

    @Test
    fun orderAddressesIpv4FirstPromotesIpv4AheadOfIpv6() {
        val v6 = java.net.InetAddress.getByName("2620:1ec:33::10")
        val v4a = java.net.InetAddress.getByName("204.79.197.200")
        val v4b = java.net.InetAddress.getByName("13.107.21.200")
        val ordered = EdgeTts.orderAddressesIpv4First(listOf(v6, v4a, v4b))
        assertEquals(listOf(v4a, v4b, v6), ordered)
    }

    @Test
    fun resolveEffectiveVoiceSwitchesEnglishVoiceToMultilingualWhenTextHasChinese() {
        // Giải thích tiếng Trung cho câu hỏi tiếng Anh (language=en-US) không thể dùng giọng thuần tiếng Anh, nếu không Microsoft trả về 0 byte
        assertEquals(
            "zh-CN-XiaoxiaoNeural",
            EdgeTts.resolveEffectiveVoice("\u89e3\u6790\uff1a went", "", "en-US")
        )
        assertEquals(
            "zh-CN-XiaoxiaoNeural",
            EdgeTts.resolveEffectiveVoice("\u82f9\u679c: apple", "en-GB-SoniaNeural", "en-GB")
        )
        // Văn bản thuần tiếng Anh giữ nguyên giọng tiếng Anh
        assertEquals(
            "en-US-JennyNeural",
            EdgeTts.resolveEffectiveVoice("She went to school yesterday.", "", "en-US")
        )
        assertEquals(
            "en-GB-SoniaNeural",
            EdgeTts.resolveEffectiveVoice("Hello world 123", "en-GB-SoniaNeural", "en-US")
        )
        // Giọng đa ngôn ngữ giữ nguyên
        assertEquals(
            "zh-CN-YunxiNeural",
            EdgeTts.resolveEffectiveVoice("apple \u82f9\u679c", "zh-CN-YunxiNeural", "en-US")
        )
        // Văn bản tiếng Việt mặc định dùng giọng tiếng Việt; giọng chỉ định giữ nguyên nếu không có chữ Hán
        assertEquals(
            "vi-VN-HoaiMyNeural",
            EdgeTts.resolveEffectiveVoice("Thủ đô của Việt Nam là Hà Nội.", "", "")
        )
        assertEquals(
            "vi-VN-HoaiMyNeural",
            EdgeTts.resolveEffectiveVoice("Xin chào các bạn!", "", "vi-VN")
        )
        assertEquals(
            "vi-VN-NamMinhNeural",
            EdgeTts.resolveEffectiveVoice("Xin chào", "vi-VN-NamMinhNeural", "")
        )
        assertEquals(
            "zh-CN-XiaoxiaoNeural",
            EdgeTts.resolveEffectiveVoice("\u4f60\u597d", "", "")
        )
        assertEquals(
            "zh-CN-XiaoxiaoNeural",
            EdgeTts.resolveEffectiveVoice("\u4f60\u597d", "vi-VN-HoaiMyNeural", "vi-VN")
        )
    }

    @Test
    fun ssmlFallbackLanguageDefaultsToVietnamese() {
        val ssml = EdgeTtsProtocol.buildSsmlMessage("req1", "ts", "", "+0%", "Xin chào")
        assertTrue(ssml.contains("xml:lang='vi-VN'"))
        val ssmlVi = EdgeTtsProtocol.buildSsmlMessage("req2", "ts", "vi-VN-HoaiMyNeural", "+0%", "Xin chào")
        assertTrue(ssmlVi.contains("xml:lang='vi-VN'"))
    }

    @Test
    fun hasSpeakableContentRejectsPurePunctuationAndBlanks() {
        assertTrue(!EdgeTts.hasSpeakableContent("   ____ ... ?!  "))
        assertTrue(EdgeTts.hasSpeakableContent("A"))
        assertTrue(EdgeTts.hasSpeakableContent("Giải thích: 3+5=8"))
    }
}

package com.studyontv.tv

import com.studyontv.tv.LearningEngine.Companion.collapseCjkSpaces
import com.studyontv.tv.LearningEngine.Companion.matchesTextAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ST-606: Kiểm thử hồi quy bỏ dấu câu khi chấm câu hỏi điền khuyết / nhập giọng nói.
 */
class TextAnswerMatchTest {

    @Test
    fun matchesVietnameseVoiceInputWithPunctuation() {
        assertTrue(matchesTextAnswer("Hà Nội.", "Hà Nội"))
        assertTrue(matchesTextAnswer("Hà Nội, Việt Nam!", "Hà Nội Việt Nam"))
        assertTrue(matchesTextAnswer("Hà Nội", "Hà Nội."))
        assertTrue(matchesTextAnswer("“Học Trước Xem Sau”!", "Học Trước Xem Sau"))
        assertFalse(matchesTextAnswer("Hà Nội.", "Đà Nẵng"))
    }

    @Test
    fun matchesEnglishVoiceInputWithPunctuationAndCase() {
        assertTrue(matchesTextAnswer("Apple.", "apple"))
        assertTrue(matchesTextAnswer("Hello, world!", "hello world"))
        assertTrue(matchesTextAnswer("Don't!", "don't"))
        assertFalse(matchesTextAnswer("Hello world.", "hello earth"))
    }

    @Test
    fun preservesMathSemanticsWhileStrippingTrailingPunctuation() {
        assertTrue(matchesTextAnswer("3.14\u3002", "3.14"))
        assertTrue(matchesTextAnswer("3.14.", "3.14"))
        assertFalse(matchesTextAnswer("3.14", "314"))

        assertTrue(matchesTextAnswer("-5\u3002", "-5"))
        assertFalse(matchesTextAnswer("-5", "5"))

        assertTrue(matchesTextAnswer("1/2\u3002", "1/2"))
        assertFalse(matchesTextAnswer("1/2", "12"))

        assertTrue(matchesTextAnswer("50%\u3002", "50%"))
        assertFalse(matchesTextAnswer("50%", "50"))
    }

    @Test
    fun handlesEmptyAndPurePunctuationSafely() {
        assertFalse(matchesTextAnswer("", "Đáp án"))
        assertFalse(matchesTextAnswer("...", "Đáp án"))
        assertFalse(matchesTextAnswer("...", ""))
        // Nếu bản thân đáp án chỉ là dấu câu thì khớp chính xác vẫn vượt qua
        assertTrue(matchesTextAnswer("\uff1f", "?"))
    }

    @Test
    fun collapseCjkSpacesRemovesSpacesOnlyBetweenCjkCharacters() {
        // ST-608: cài đặt bằng khoảng mã ký tự thuần túy thay cho regex \p{IsHan}
        assertEquals("", collapseCjkSpaces(""))
        assertEquals("\u5e8a\u524d\u660e\u6708\u5149", collapseCjkSpaces("\u5e8a\u524d \u660e\u6708\u5149"))
        assertEquals("\u5e8a\u524d\u660e\u6708\u5149", collapseCjkSpaces("\u5e8a\u524d   \t \u660e\u6708\u5149"))
        assertEquals("hello world", collapseCjkSpaces("hello world"))
        assertEquals("\u4e2d\u6587 English \u6df7\u5408 123", collapseCjkSpaces("\u4e2d \u6587 English \u6df7 \u5408 123"))
        // CJK Extension A (\u3400..\u4DBF) và ký tự tương thích (\uF900..\uFAFF)
        assertEquals("\u3400\u4E00", collapseCjkSpaces("\u3400 \u4E00"))
        assertEquals("\uF900\u4E2D", collapseCjkSpaces("\uF900   \u4E2D"))
    }
}

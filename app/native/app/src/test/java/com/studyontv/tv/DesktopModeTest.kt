package com.studyontv.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopModeTest {

    @Test
    fun opensChooserWhenEnablingOrWhenDisablingFormerDefaultHome() {
        // Bật màn hình chính TV luôn mở hộp thoại chọn
        assertTrue(DesktopMode.shouldOpenChooserAfterToggle(on = true, wasDefault = false))
        assertTrue(DesktopMode.shouldOpenChooserAfterToggle(on = true, wasDefault = true))
        // Tắt màn hình chính TV khi trước đó là mặc định: phải mở hộp thoại chọn để trả về màn hình chính hệ thống
        assertTrue(DesktopMode.shouldOpenChooserAfterToggle(on = false, wasDefault = true))
        // Tắt màn hình chính TV khi trước đó không phải mặc định: không làm phiền màn hình chính hiện tại
        assertFalse(DesktopMode.shouldOpenChooserAfterToggle(on = false, wasDefault = false))
    }
}

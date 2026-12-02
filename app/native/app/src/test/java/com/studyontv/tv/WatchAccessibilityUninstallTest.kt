package com.studyontv.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchAccessibilityUninstallTest {

    @Test
    fun detectsVietnameseAndEnglishUninstallPromptsIncludingAlertDialog() {
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("Học Trước Xem Sau", "Bạn có muốn gỡ cài đặt ứng dụng này không?")
            )
        )
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("Do you want to uninstall StudyOnTV?")
            )
        )
        assertTrue(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "com.android.packageinstaller.UninstallAlertDialogFragment",
                texts = listOf("StudyOnTV EU"),
                selfLabels = setOf("StudyOnTV EU")
            )
        )
    }

    @Test
    fun ignoresThirdPartyAppUninstallOrNonUninstallDialogs() {
        assertFalse(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "com.android.packageinstaller.UninstallAlertDialogFragment",
                texts = listOf("YouTube", "Bạn có muốn gỡ cài đặt ứng dụng này không?")
            )
        )
        assertFalse(
            WatchAccessibilityService.isSelfUninstallPrompt(
                className = "android.app.AlertDialog",
                texts = listOf("Học Trước Xem Sau", "Cài đặt hoàn tất")
            )
        )
    }

    @Test
    fun ignoresMiuiSecurityCenterOverlayWindowsButKeepsRealActivities() {
        val miui = "com.miui.securitycenter"
        assertTrue(SystemSettingsGuard.isVendorSecurityCenter(miui))
        // Cửa sổ phụ của Xiaomi Security Center phía trên ứng dụng khác (không phải Activity/Dialog) phải bị bỏ qua
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "android.widget.FrameLayout", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "android.widget.LinearLayout", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.privacy.PrivacyBannerView", true))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, null, true))
        // Activity hoặc Dialog quản lý ứng dụng / cấp quyền thật của Xiaomi vẫn phải giữ lại và chặn
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.appmanager.ApplicationsDetailsActivity", true))
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "com.miui.securityscan.MainActivity", true))
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow(miui, "miuix.appcompat.app.AlertDialog", true))
        // Ứng dụng bên thứ ba bình thường không bị ảnh hưởng; nhưng Toast/PopupWindow bị bỏ qua
        assertFalse(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tencent.mm", "com.tencent.mm.ui.LauncherUI", false))
        assertTrue(WatchAccessibilityService.shouldIgnoreOverlayWindow("com.tencent.mm", "android.widget.Toast", false))
    }

    @Test
    fun activeWindowFilterBlocksVendorOverlaysAndSystemWindowsWithoutBreakingNormalApps() {
        val self = "com.studyontv.tv"
        val appType = WatchAccessibilityService.WINDOW_TYPE_APPLICATION
        val systemType = 3 // AccessibilityWindowInfo.TYPE_SYSTEM
        // Ứng dụng bình thường (TYPE_APPLICATION hoặc không lấy được loại cửa sổ) nhận diện bình thường
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, appType))
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, null))
        // Cửa sổ phủ hệ thống (không phải TYPE_APPLICATION) lọc hết
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.tencent.mm", self, false, false, false, systemType))
        // Trung tâm bảo mật hãng: lọc cửa sổ hệ thống hoặc loại không xác định, giữ lại TYPE_APPLICATION thật
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, systemType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, null))
        assertTrue(WatchAccessibilityService.isAcceptableActiveWindow("com.miui.securitycenter", self, false, false, true, appType))
        // Lọc bản thân ứng dụng, cửa sổ tạm thời và bàn phím nhập liệu
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow(self, self, false, false, false, appType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.android.systemui", self, true, false, false, appType))
        assertFalse(WatchAccessibilityService.isAcceptableActiveWindow("com.sohu.inputmethod.sogou", self, false, true, false, appType))
    }

    @Test
    fun disablesKeyFilterOnHisenseVidaaDevicesToPreserveVendorVolumeUi() {
        // Hisense / VIDAA (kể cả firmware VIDDA_TV và Jamdeo) tắt lọc phím cả ở trang làm bài để giữ thanh âm lượng gốc của hãng
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Hisense", "Hisense", "VIDAA_TV"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "hisense", "hisense", "32X8N-PRO"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Unknown", "Unknown", "VIDDA_TV"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(true, "Jamdeo", "Jamdeo", "TV"))
        // Các hãng TV khác bật khi cần chặn phím Home, bình thường tắt
        assertTrue(WatchAccessibilityService.shouldRequestKeyFilter(true, "Xiaomi", "Xiaomi", "MiTV-MOOQ0"))
        assertTrue(WatchAccessibilityService.shouldRequestKeyFilter(true, "TCL", "TCL", "75Q10G"))
        assertFalse(WatchAccessibilityService.shouldRequestKeyFilter(false, "Xiaomi", "Xiaomi", "MiTV-MOOQ0"))
    }
}

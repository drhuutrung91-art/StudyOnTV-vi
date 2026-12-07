package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun detectsPipAndVendorFreeformFloatingVideoOverLearningOrHome() {
        val self = "com.studyontv.mobile"
        val tiktok = "com.ss.android.ugc.aweme"
        val course = "com.example.course"
        val app = WatchAccessibilityService.WINDOW_TYPE_APPLICATION
        val sys = 3

        val pipWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(tiktok, app, layer = 10, inPictureInPicture = true, width = 360, height = 640)
        )
        assertEquals(
            tiktok,
            WatchAccessibilityService.findFloatingExternalPackage(pipWindows, self, self) { it == course }
        )

        val freeformWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(tiktok, app, layer = 25, inPictureInPicture = false, width = 420, height = 720)
        )
        assertEquals(
            tiktok,
            WatchAccessibilityService.findFloatingExternalPackage(freeformWindows, self, self) { it == course }
        )

        val safeWindows = listOf(
            WatchAccessibilityService.WindowSnapshot(tiktok, app, layer = 5, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(self, app, layer = 10, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(course, app, layer = 25, inPictureInPicture = false, width = 420, height = 720),
            WatchAccessibilityService.WindowSnapshot("com.android.systemui", sys, layer = 99, inPictureInPicture = false, width = 1080, height = 100),
            WatchAccessibilityService.WindowSnapshot(tiktok, app, layer = 30, inPictureInPicture = false, width = 0, height = 0)
        )
        assertNull(
            WatchAccessibilityService.findFloatingExternalPackage(safeWindows, self, self) { it == course }
        )

        val home = "com.miui.home"
        val homeFloating = listOf(
            WatchAccessibilityService.WindowSnapshot(home, app, layer = 2, inPictureInPicture = false, width = 1080, height = 2400),
            WatchAccessibilityService.WindowSnapshot(tiktok, app, layer = 20, inPictureInPicture = false, width = 400, height = 700)
        )
        assertEquals(
            tiktok,
            WatchAccessibilityService.findFloatingExternalPackage(homeFloating, home, self) { it == home }
        )
    }
}

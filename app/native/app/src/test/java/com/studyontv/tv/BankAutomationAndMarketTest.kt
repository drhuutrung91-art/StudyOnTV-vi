package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class BankAutomationAndMarketTest {

    @Test
    fun bankMarketAreAllPrivateRejectsEmptyAndMixedPublicRecords() {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val lan = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10))
        val pub = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))

        assertFalse(BankMarket.areAllPrivate(emptyArray()))
        assertTrue(BankMarket.areAllPrivate(arrayOf(loopback)))
        assertTrue(BankMarket.areAllPrivate(arrayOf(loopback, lan)))
        assertFalse(BankMarket.areAllPrivate(arrayOf(loopback, pub)))
        assertFalse(BankMarket.areAllPrivate(arrayOf(pub)))
    }

    @Test
    fun updaterEffectiveCachedInfoSuppressesStaleCacheInLocalOnlyMode() {
        val stale = Updater.Info(
            latest = "9.9.9",
            current = "0.5.3",
            force = false,
            notes = "notes",
            url = "https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/download/v9.9.9/StudyOnTV-Android-TV-v9.9.9.apk",
            source = "GitHub Release"
        )
        assertNull(Updater.effectiveCachedInfo(stale, localOnly = true))
        assertEquals(stale, Updater.effectiveCachedInfo(stale, localOnly = false))
    }

    @Test
    fun bankAutomationFormatFailureMessagePreservesRootCauseDetail() {
        val withDetail = BankAutomation.formatFailureMessage(
            "Đồng bộ thất bại",
            "bộ đề cục bộ đã được giữ lại",
            IllegalArgumentException("Bộ đề từ xa có ID hoặc đề bài bị trùng lặp")
        )
        assertTrue(withDetail.contains("Bộ đề từ xa có ID hoặc đề bài bị trùng lặp"))
        assertTrue(withDetail.contains("bộ đề cục bộ đã được giữ lại"))

        val withoutDetail = BankAutomation.formatFailureMessage(
            "Tự động bổ sung câu hỏi thất bại",
            "câu hỏi hiện có vẫn được giữ lại",
            RuntimeException()
        )
        assertEquals("Tự động bổ sung câu hỏi thất bại, câu hỏi hiện có vẫn được giữ lại", withoutDetail)
    }

    @Test
    fun bankAutomationDetectsPermanentFailuresAndBacksOffTransientErrors() {
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("API Key không hợp lệ hoặc không có quyền, vui lòng kiểm tra lại khóa đã nhập")))
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("Tài khoản không đủ số dư, vui lòng nạp tiền trên nền tảng nhà cung cấp dịch vụ rồi thử lại")))
        assertTrue(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("Địa chỉ API hoặc tên mô hình không tồn tại (HTTP 404)")))
        assertFalse(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("Kết nối api.deepseek.com quá thời gian")))
        assertFalse(BankAutomation.isPermanentAutoAiFailure(IllegalStateException("Mô hình không trả về JSON đúng yêu cầu:")))

        assertEquals(15 * 60_000L, BankAutomation.computeAutoAiBackoffMs(1))
        assertEquals(30 * 60_000L, BankAutomation.computeAutoAiBackoffMs(2))
        assertEquals(60 * 60_000L, BankAutomation.computeAutoAiBackoffMs(3))
        assertEquals(120 * 60_000L, BankAutomation.computeAutoAiBackoffMs(4))
        assertEquals(240 * 60_000L, BankAutomation.computeAutoAiBackoffMs(5))
        assertEquals(240 * 60_000L, BankAutomation.computeAutoAiBackoffMs(10))
    }

    @Test
    fun updateInstallReceiverClassifiesUserCancellationInsteadOfIncompatible() {
        val canceled = UpdateInstallReceiver.formatInstallFailure(
            android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            "INSTALL_FAILED_USER_RESTRICTED: Failed INSTALL_CANCELED_BY_USER"
        )
        assertTrue("Expected cancel prompt, got: $canceled", canceled.contains("hủy") || canceled.contains("quyền"))
        assertFalse("Must not falsely claim incompatible: $canceled", canceled.contains("không tương thích"))

        val rejected = UpdateInstallReceiver.formatInstallFailure(
            android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED,
            "INSTALL_FAILED_ABORTED: User rejected permissions"
        )
        assertTrue(rejected.contains("hủy") || rejected.contains("quyền"))

        val permDenied = UpdateInstallReceiver.formatInstallFailure(
            1,
            "INSTALL_FAILED_INTERNAL_ERROR: Permission Denied"
        )
        assertTrue(permDenied.contains("không rõ nguồn gốc") || permDenied.contains("quyền"))

        val realIncompat = UpdateInstallReceiver.formatInstallFailure(
            android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            "INSTALL_FAILED_NO_MATCHING_ABIS"
        )
        assertTrue(realIncompat.contains("không tương thích"))
    }

    @Test
    fun webShellDetectsMissingWebViewCauseChain() {
        val leaf = RuntimeException("android.webkit.WebViewFactory\$MissingWebViewPackageException: com.google.android.webview")
        val wrapped = RuntimeException("Unable to start activity", leaf)
        assertTrue(WebShell.isWebViewUnavailable(wrapped))
        assertTrue(WebShell.isWebViewUnavailable(UnsatisfiedLinkError("libwebviewchromium.so")))

        // HarmonyOS SDK 28 thiếu WebView Provider gây NPE khi đọc PackageInfo.packageName trong ensureProviderCreated
        val harmonyNpe = NullPointerException(
            "Attempt to read from field 'java.lang.String android.content.pm.PackageInfo.packageName' on a null object reference"
        )
        assertTrue(WebShell.isWebViewUnavailable(RuntimeException("Unable to start activity", harmonyNpe)))

        val providerStackNpe = NullPointerException("provider null").apply {
            stackTrace = arrayOf(
                StackTraceElement("android.webkit.WebView", "ensureProviderCreated", "WebView.java", 2678)
            )
        }
        assertTrue(WebShell.isWebViewUnavailable(providerStackNpe))

        assertFalse(WebShell.isWebViewUnavailable(IllegalStateException("normal runtime error")))
        assertFalse(WebShell.isWebViewUnavailable(NullPointerException("unrelated null dereference")))
    }

    @Test
    fun overlayAccessDeduplicatesRepeatedProbeWarningsUntilOutcomeChanges() {
        OverlayAccess.invalidate()
        assertTrue(OverlayAccess.shouldLogProbeOutcome("fail:bad-token:err"))
        assertFalse(OverlayAccess.shouldLogProbeOutcome("fail:bad-token:err"))
        assertTrue(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
        assertFalse(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
        OverlayAccess.invalidate()
        assertTrue(OverlayAccess.shouldLogProbeOutcome("ok:true:TYPE_APPLICATION_OVERLAY"))
    }
}

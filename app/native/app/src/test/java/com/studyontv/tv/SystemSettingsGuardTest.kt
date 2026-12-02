package com.studyontv.tv

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SystemSettingsGuardTest {

    private val selfPkg = "com.studyontv.tv"

    @Before
    fun setUp() {
        SystemSettingsGuard.revoke()
    }

    @After
    fun tearDown() {
        SystemSettingsGuard.revoke()
    }

    @Test
    fun clearsTamperAfterGuardPeriodOnNormalExternalApp() {
        val t0 = 10_000L
        SystemSettingsGuard.flagTamperAttempt(t0)
        assertTrue(SystemSettingsGuard.tamperActive(t0))

        // Quay lại màn hình chính trong 500ms: vẫn trong cửa sổ bảo vệ 1.5s, chưa xóa ngay
        assertTrue(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = "com.android.launcher3",
                selfPackage = selfPkg,
                isSettingsPkg = false,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + 500L
            )
        )
        assertTrue(SystemSettingsGuard.tamperActive(t0 + 500L))

        // Ở lại màn hình chính quá 1.5s sẽ tự động xóa qua đồng bộ định kỳ, tránh khóa vĩnh viễn
        assertFalse(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = "com.android.launcher3",
                selfPackage = selfPkg,
                isSettingsPkg = false,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + SystemSettingsGuard.TAMPER_CLEAR_GUARD_MS
            )
        )
        assertFalse(SystemSettingsGuard.tamperActive(t0 + SystemSettingsGuard.TAMPER_CLEAR_GUARD_MS))
    }

    @Test
    fun keepsBlockingWhileRemainingInSettingsOrPackageInstaller() {
        val t0 = 20_000L
        SystemSettingsGuard.flagTamperAttempt(t0)

        // Ở lại Cài đặt hệ thống quá 1.5s hoặc hơn 60s vẫn tiếp tục chặn
        assertTrue(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = "com.android.settings",
                selfPackage = selfPkg,
                isSettingsPkg = true,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + SystemSettingsGuard.TAMPER_MAX_DURATION_MS + 5_000L
            )
        )
        assertTrue(SystemSettingsGuard.tamperActive(t0 + SystemSettingsGuard.TAMPER_MAX_DURATION_MS + 5_000L, hasForegroundPackage = true))

        // Ở lại trang xác nhận gỡ cài đặt (packageinstaller) quá 1.5s vẫn tiếp tục chặn
        assertTrue(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = "com.google.android.packageinstaller",
                selfPackage = selfPkg,
                isSettingsPkg = false,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + SystemSettingsGuard.TAMPER_CLEAR_GUARD_MS + 10_000L
            )
        )
        assertTrue(SystemSettingsGuard.tamperActive(t0 + SystemSettingsGuard.TAMPER_CLEAR_GUARD_MS + 10_000L, hasForegroundPackage = true))
    }

    @Test
    fun expiresTamperInOverlayOnlyModeWhenForegroundPackageUnknown() {
        val t0 = 30_000L
        SystemSettingsGuard.flagTamperAttempt(t0)

        // Chế độ chỉ cửa sổ nổi (pkg == null): vẫn chặn trong thời gian bảo vệ tối đa
        assertTrue(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = null,
                selfPackage = selfPkg,
                isSettingsPkg = false,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + SystemSettingsGuard.TAMPER_MAX_DURATION_MS - 1L
            )
        )

        // Sau thời gian bảo vệ tối đa tự hết hạn, tránh khóa vĩnh viễn trên thiết bị không lấy được tên gói
        assertFalse(
            SystemSettingsGuard.evaluateBlocked(
                awake = true,
                monitoring = true,
                unlimited = false,
                pkg = null,
                selfPackage = selfPkg,
                isSettingsPkg = false,
                blockSettings = true,
                recentlyVerified = false,
                now = t0 + SystemSettingsGuard.TAMPER_MAX_DURATION_MS
            )
        )
        assertFalse(SystemSettingsGuard.tamperActive(t0 + SystemSettingsGuard.TAMPER_MAX_DURATION_MS, hasForegroundPackage = false))
    }
}

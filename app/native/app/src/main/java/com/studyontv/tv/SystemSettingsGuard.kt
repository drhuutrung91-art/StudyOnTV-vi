package com.studyontv.tv

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings

/**
 * Nhận diện và cho phép đi qua Cài đặt hệ thống cùng "Quản lý ứng dụng / Trình quản lý thiết bị" của hãng.
 *
 * Sau khi bật "Chống gỡ cài đặt" bằng Device Admin thông thường trên máy tính bảng Android, không thể xóa trực tiếp từ màn hình chính, nhưng nếu vào được
 * "Quản lý ứng dụng / Ứng dụng quản trị thiết bị" trong Cài đặt hệ thống hoặc trình quản lý của hãng, trẻ vẫn có thể hủy kích hoạt rồi gỡ cài đặt; ngoài ra trong "Khung giờ tự do" hoặc khi phụ huynh bấm "Mở khóa tạm thời"
 * cho trẻ xem máy tính bảng, vẫn cần canh giữ lối vào Cài đặt hệ thống (chỉ cho qua khi tắt tổng kiểm soát, tắt kiểm soát không giới hạn hoặc phụ huynh vừa xác thực mật khẩu).
 */
object SystemSettingsGuard {
    /** Tên gói lõi của Cài đặt hệ thống gốc / TV */
    private val CORE_SETTINGS = setOf(
        "com.android.settings",
        "com.android.tv.settings",
        "com.google.android.tv.settings",
        // Samsung
        "com.samsung.accessibility"
    )

    /** Tên gói "Quản lý ứng dụng / Trung tâm bảo mật / Quản lý điện thoại" của các hãng máy tính bảng/điện thoại Trung Quốc (thường bật lớp phủ riêng tư không phải Activity đè lên ứng dụng khác, cần phân biệt trang thật với lớp phủ) */
    private val VENDOR_SECURITY_CENTERS = setOf(
        // Xiaomi / Redmi (MIUI / HyperOS): chi tiết ứng dụng và quản lý ứng dụng thực tế chạy trong Security Center
        "com.miui.securitycenter",
        "com.miui.guardprovider",
        // OPPO / OnePlus / realme (ColorOS)
        "com.coloros.safecenter",
        "com.oplus.safecenter",
        "com.oplus.appdetail",
        // vivo / iQOO (OriginOS)
        "com.vivo.permissionmanager",
        "com.iqoo.secure",
        // Huawei / Honor (HarmonyOS / MagicOS)
        "com.huawei.systemmanager",
        "com.hihonor.systemmanager",
        // Lenovo Legion / Xiaoxin Pad (ZUI)
        "com.zui.safecenter"
    )

    /** Tên gói Cài đặt hệ thống và "Quản lý ứng dụng / Trung tâm bảo mật" trên TV / máy tính bảng, điện thoại phổ biến */
    private val KNOWN = CORE_SETTINGS + VENDOR_SECURITY_CENTERS

    fun isVendorSecurityCenter(pkg: String?): Boolean = pkg != null && pkg in VENDOR_SECURITY_CENTERS
    const val GRACE_MS = 120_000L
    const val TAMPER_CLEAR_GUARD_MS = 1_500L
    /** Thời gian tồn tại tối đa của khóa chống gỡ cài đặt ở chế độ chỉ có cửa sổ nổi (không nhận diện được gói tiền cảnh pkg == null), tránh khóa chết vĩnh viễn */
    const val TAMPER_MAX_DURATION_MS = 60_000L

    @Volatile private var resolved = false
    private var resolvedPackage: String? = null
    private var resolvedPackages: Set<String> = emptySet()

    /** Thời hạn cho phép đi qua sau khi phụ huynh xác nhận danh tính (elapsedRealtime) */
    @Volatile private var until = 0L

    /** Dấu thời gian chặn khi phát hiện hủy kích hoạt quản trị thiết bị hoặc gỡ cài đặt ứng dụng này (>0 nghĩa là đang chờ chặn, được xóa bởi grant/revoke hoặc khi chuyển sang ứng dụng khác) */
    @Volatile private var tamperAt = 0L

    fun active(now: Long = SystemClock.elapsedRealtime()): Boolean = until > 0L && now < until

    fun grant(durationMs: Long = GRACE_MS, now: Long = SystemClock.elapsedRealtime()) {
        tamperAt = 0L
        until = now + durationMs
    }

    fun revoke() {
        until = 0L
        tamperAt = 0L
    }

    fun flagTamperAttempt(now: Long = SystemClock.elapsedRealtime()) {
        tamperAt = now.coerceAtLeast(1L)
    }

    fun tamperActive(now: Long = SystemClock.elapsedRealtime(), hasForegroundPackage: Boolean = true): Boolean {
        val flaggedAt = tamperAt
        if (flaggedAt <= 0L) return false
        if (!hasForegroundPackage && now - flaggedAt >= TAMPER_MAX_DURATION_MS) {
            tamperAt = 0L
            return false
        }
        return true
    }

    internal fun syncTamperState(
        pkg: String?,
        selfPackage: String?,
        isSettingsPkg: Boolean,
        now: Long
    ) {
        val flaggedAt = tamperAt
        if (flaggedAt <= 0L) return
        val elapsed = now - flaggedAt
        if (pkg.isNullOrEmpty()) {
            if (elapsed >= TAMPER_MAX_DURATION_MS) tamperAt = 0L
            return
        }
        if (elapsed < TAMPER_CLEAR_GUARD_MS) return
        if (pkg == selfPackage || Foreground.isTransient(pkg)) return
        if (pkg.contains("packageinstaller", ignoreCase = true) || isSettingsPkg) return
        tamperAt = 0L
    }

    /** Đồng bộ định kỳ tên gói tiền cảnh hiện tại và trạng thái tamper: tự động xóa sau khi rời Cài đặt/Trình cài đặt đủ 1.5s, tự hết hạn khi quá giới hạn nếu không có khả năng nhận diện tên gói */
    fun syncForeground(context: Context, pkg: String?, now: Long = SystemClock.elapsedRealtime()) {
        if (tamperAt <= 0L) return
        val isSettingsPkg = !pkg.isNullOrEmpty() && isSettings(context, pkg)
        syncTamperState(pkg, context.packageName, isSettingsPkg, now)
    }

    /** Xóa cờ chặn gỡ cài đặt/hủy kích hoạt sau khi chuyển sang ứng dụng ngoài bình thường quá 1.5s, tránh sót lại trên màn hình chính */
    fun onExternalWindowChanged(context: Context, pkg: String?, now: Long = SystemClock.elapsedRealtime()) {
        syncForeground(context, pkg, now)
    }

    /**
     * Được gọi khi Device Admin nhận yêu cầu hủy kích hoạt, hoặc dịch vụ trợ năng bắt được hộp thoại gỡ cài đặt ứng dụng này.
     * Ngay cả khi máy tính bảng chưa cấp quyền Trợ năng / Truy cập sử dụng (chỉ bật cửa sổ nổi), vẫn có thể dựng ngay khóa mật khẩu Cài đặt hệ thống.
     */
    fun onPotentialTamper(context: Context): Boolean = try {
        DeviceRuntime.ensure(context)
        val config = DeviceRuntime.store.config()
        val status = DeviceRuntime.learning.status()
        val unlimited = status.optJSONObject("override")?.optString("mode") == "indefinite"
        if (config.optBoolean("supervisionEnabled", true) && !unlimited &&
            config.optBoolean("blockSettingsDuringControl", true) &&
            !active() && !AdminAuth.recentlyVerified()
        ) {
            Diag.warn("Guard", "Phát hiện thao tác tắt chống gỡ cài đặt hoặc gỡ cài đặt ứng dụng này, kích hoạt khóa chặn cài đặt")
            flagTamperAttempt()
            val serviceAlreadyRunning = GateService.running
            GateService.ensureRunning(context, "tamper_guard")
            if (serviceAlreadyRunning) {
                GateService.refreshNow()
            } else {
                // Khoảng trống ngay sau khi khởi động (#97): GateService chưa kịp sẵn sàng thì mở thẳng khóa mật khẩu cài đặt
                runCatching {
                    val lockIntent = Intent(context, GateActivity::class.java)
                        .putExtra("reason", "settings")
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        )
                    context.startActivity(lockIntent)
                }
            }
            true
        } else false
    } catch (_: Throwable) {
        false
    }

    private fun ensureResolved(context: Context) {
        if (resolved) return
        synchronized(this) {
            if (resolved) return
            val pm = context.packageManager
            val self = context.packageName
            fun resolvePkg(intent: Intent): String? = try {
                pm.resolveActivity(intent, 0)?.activityInfo?.packageName
                    ?.takeIf { it.isNotEmpty() && it != "android" && it != self }
            } catch (_: Throwable) { null }

            val primary = resolvePkg(Intent(Settings.ACTION_SETTINGS))
            val set = LinkedHashSet<String>()
            if (primary != null) set.add(primary)
            listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", self, null)),
                Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
                Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
                Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            ).forEach { intent -> resolvePkg(intent)?.let { set.add(it) } }
            resolvedPackage = primary
            resolvedPackages = set
            resolved = true
        }
    }

    /** Tên gói ứng dụng chính "Cài đặt" của hệ thống */
    fun settingsPackage(context: Context): String? {
        ensureResolved(context)
        return resolvedPackage
    }

    fun isSettings(context: Context, pkg: String): Boolean {
        ensureResolved(context)
        return pkg in KNOWN || pkg in resolvedPackages
    }

    internal fun evaluateBlocked(
        awake: Boolean,
        monitoring: Boolean,
        unlimited: Boolean,
        pkg: String?,
        selfPackage: String?,
        isSettingsPkg: Boolean,
        blockSettings: Boolean,
        recentlyVerified: Boolean,
        now: Long
    ): Boolean {
        if (!awake || !monitoring || unlimited || !blockSettings || recentlyVerified || active(now)) return false
        if (tamperAt > 0L) syncTamperState(pkg, selfPackage, isSettingsPkg, now)
        return (pkg != null && isSettingsPkg) || tamperActive(now, hasForegroundPackage = !pkg.isNullOrEmpty())
    }

    /**
     * Trong thời gian bật kiểm soát (gồm thời lượng dùng sau khi trả lời câu hỏi, khung giờ tự do, mở khóa tạm thời của phụ huynh), có chặn Cài đặt hệ thống và Quản lý ứng dụng lại hay không.
     * Chỉ cho qua khi phụ huynh đã bật "Tắt kiểm soát không giới hạn" (`unlimited = true`), tắt công tắc này, hoặc vừa xác thực mật khẩu quản trị.
     */
    fun blocked(
        context: Context,
        awake: Boolean,
        monitoring: Boolean,
        unlimited: Boolean,
        pkg: String?,
        blockSettings: Boolean,
        recentlyVerified: Boolean,
        now: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val isSettingsPkg = !pkg.isNullOrEmpty() && isSettings(context, pkg)
        return evaluateBlocked(
            awake = awake,
            monitoring = monitoring,
            unlimited = unlimited,
            pkg = pkg,
            selfPackage = context.packageName,
            isSettingsPkg = isSettingsPkg,
            blockSettings = blockSettings,
            recentlyVerified = recentlyVerified,
            now = now
        )
    }
}

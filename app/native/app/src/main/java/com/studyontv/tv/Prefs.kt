package com.studyontv.tv

import android.content.Context





object Prefs {
    private const val FILE = "sotv"
    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    
    fun localPort(c: Context): Int = sp(c).getInt("local_port", 8099)
    fun setLocalPort(c: Context, port: Int) = sp(c).edit().putInt("local_port", port).apply()

    fun localBase(c: Context): String = "http://127.0.0.1:" + localPort(c) + "/"

    fun onboarded(c: Context): Boolean = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, v: Boolean) = sp(c).edit().putBoolean("onboarded", v).apply()

    

    fun deviceName(c: Context): String =
        sp(c).getString("device_name", android.os.Build.MODEL ?: "TV phòng khách") ?: "TV phòng khách"
    fun setDeviceName(c: Context, v: String) = sp(c).edit().putString("device_name", v).apply()

    @Synchronized
    fun deviceId(c: Context): String {
        val p = sp(c)
        val existing = p.getString("device_id", null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val generated = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        p.edit().putString("device_id", generated).apply()
        return generated
    }

    
    fun updateInfo(c: Context): String = sp(c).getString("update_info", "") ?: ""
    fun setUpdateInfo(c: Context, v: String) = sp(c).edit().putString("update_info", v).apply()
    fun updateCheckedAt(c: Context): Long = sp(c).getLong("update_checked_at", 0L)
    fun setUpdateCheckedAt(c: Context, v: Long) = sp(c).edit().putLong("update_checked_at", v).apply()
    fun updateApi(c: Context): String = sp(c).getString("update_api", "") ?: ""
    fun setUpdateApi(c: Context, v: String) = sp(c).edit().putString("update_api", v).apply()
    /** null nghĩa là dùng danh sách mirror mặc định */
    fun updateMirrors(c: Context): String? = sp(c).getString("update_mirrors", null)
    fun setUpdateMirrors(c: Context, v: String?) = sp(c).edit().apply { if (v == null) remove("update_mirrors") else putString("update_mirrors", v) }.apply()
    fun updateLastSource(c: Context): String = sp(c).getString("update_last_source", "") ?: ""
    fun setUpdateLastSource(c: Context, v: String) = sp(c).edit().putString("update_last_source", v).apply()
    fun updateLog(c: Context): String = sp(c).getString("update_log", "") ?: ""
    fun setUpdateLog(c: Context, v: String) = sp(c).edit().putString("update_log", v).apply()

    /** Nguyên nhân cài đặt thất bại gần nhất (nguyên văn do PackageInstaller của hệ thống trả về), sẽ xóa trống sau khi cài thành công */
    fun updateInstallError(c: Context): String = sp(c).getString("update_install_error", "") ?: ""
    fun setUpdateInstallError(c: Context, v: String) = sp(c).edit().putString("update_install_error", v).apply()

    /**
     * Ảnh chụp trạng thái cài đặt cập nhật trực tuyến (JSON). Sau khi bàn giao cài đặt, tiến trình hay bị firmware TV tắt ngay;
     * lưu đồng bộ xuống đĩa (commit) giúp sau khi khởi động lại bảng điều khiển vẫn biết đang chờ xác nhận hay lỗi chưa xong.
     */
    fun installSnapshot(c: Context): String = sp(c).getString("update_install_snapshot", "") ?: ""
    fun setInstallSnapshot(c: Context, v: String) {
        sp(c).edit().putString("update_install_snapshot", v).commit()
    }

    /** Có tự động tải trước ngầm gói cập nhật khi phát hiện phiên bản mới hay không (mặc định bật, EU Local-Only luôn là false) */
    fun autoDownloadUpdate(c: Context): Boolean = sp(c).getBoolean("auto_download_update", true)
    fun setAutoDownloadUpdate(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_download_update", v).apply()

    /** Bản TV mặc định bật, Mobile/Tablet mặc định tắt: tự khôi phục adb_enabled=1 và tắt hạn 7 ngày khi có WRITE_SECURE_SETTINGS (#228) */
    fun autoHealAdb(c: Context): Boolean = sp(c).getBoolean("auto_heal_adb", BuildConfig.FLAVOR == "tv")
    fun setAutoHealAdb(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_heal_adb", v).apply()

    /** Số phiên bản và SHA-256 của gói APK đã tải trước và xác thực xong sẵn sàng ở cục bộ */
    fun readyApkVersion(c: Context): String = sp(c).getString("ready_apk_version", "") ?: ""
    fun setReadyApkVersion(c: Context, v: String) = sp(c).edit().putString("ready_apk_version", v).apply()
    fun readyApkSha256(c: Context): String = sp(c).getString("ready_apk_sha256", "") ?: ""
    fun setReadyApkSha256(c: Context, v: String) = sp(c).edit().putString("ready_apk_sha256", v).apply()

    
    fun updateInProgress(c: Context): Boolean = sp(c).getLong("update_started_at", 0L).let { it > 0 && System.currentTimeMillis() - it < 10 * 60 * 1000 }
    fun setUpdateInProgress(c: Context, v: Boolean) = sp(c).edit().putLong("update_started_at", if (v) System.currentTimeMillis() else 0L).apply()

    fun serviceRunning(c: Context): Boolean = sp(c).getBoolean("service_running", false)
    fun setServiceRunning(c: Context, v: Boolean) = sp(c).edit().putBoolean("service_running", v).apply()

    /** Số lần tích lũy dịch vụ trợ năng bị hệ thống hoặc người dùng tắt, cùng thời điểm lần cuối (#120: TV Redmi có thể bị dọn nền hệ thống tắt lây) */
    fun accessibilityLostCount(c: Context): Int = sp(c).getInt("accessibility_lost_count", 0)
    fun setAccessibilityLostCount(c: Context, v: Int) = sp(c).edit().putInt("accessibility_lost_count", v).apply()
    fun accessibilityLostAt(c: Context): Long = sp(c).getLong("accessibility_lost_at", 0L)
    fun setAccessibilityLostAt(c: Context, v: Long) = sp(c).edit().putLong("accessibility_lost_at", v).apply()

    /** Đã từng tự động hỏi quyền thông báo hay chưa; sau khi từ chối sẽ không tự bật nữa, vẫn có thể yêu cầu lại thủ công từ danh sách. */
    fun notificationAsked(c: Context): Boolean = sp(c).getBoolean("notification_asked", false)
    fun setNotificationAsked(c: Context, v: Boolean) = sp(c).edit().putBoolean("notification_asked", v).apply()

    /** null = chưa bày tỏ (chưa từng được hỏi), true = đồng ý, false = từ chối */
    fun buglyConsent(c: Context): Boolean = sp(c).getBoolean("bugly_consent", false)
    fun setBuglyConsent(c: Context, v: Boolean) = sp(c).edit().putBoolean("bugly_consent", v).apply()
    fun buglyConsentAsked(c: Context): Boolean = sp(c).getBoolean("bugly_consent_asked", false)
    fun setBuglyConsentAsked(c: Context, v: Boolean) = sp(c).edit().putBoolean("bugly_consent_asked", v).apply()

    // --- Chương trình cải thiện trải nghiệm phần mềm (tải lên nhật ký vận hành và sự cố, tương thích Aliyun OSS và Worker tự dựng) ---

    /** Có tham gia chương trình cải thiện trải nghiệm phần mềm hay không (mặc định bật, phụ huynh có thể tắt bất cứ lúc nào ở trang đăng nhập hoặc trang cài đặt) */
    fun crashUploadConsent(c: Context): Boolean = sp(c).getBoolean("crash_upload_consent", true)
    fun setCrashUploadConsent(c: Context, v: Boolean) = sp(c).edit().putBoolean("crash_upload_consent", v).apply()
    fun crashUploadConsentAsked(c: Context): Boolean = sp(c).getBoolean("crash_upload_consent_asked", false)
    fun setCrashUploadConsentAsked(c: Context, v: Boolean) = sp(c).edit().putBoolean("crash_upload_consent_asked", v).apply()

    /** Dấu thời gian lần tự động gửi nhật ký chẩn đoán vận hành gần nhất (dùng để điều tiết theo chu kỳ cố định) */
    fun lastTelemetryUploadAt(c: Context): Long = sp(c).getLong("last_telemetry_upload_at", 0L)
    fun setLastTelemetryUploadAt(c: Context, ts: Long) = sp(c).edit().putLong("last_telemetry_upload_at", ts).apply()

    /**
     * URL đầu nhận Cloudflare Worker. Nếu đã điền trong trang quản trị thì ưu tiên dùng cấu hình của trang,
     * nếu chưa điền thì dùng BuildConfig.CRASH_ENDPOINT tích hợp sẵn khi build (tiêm qua local.properties / biến môi trường, không lưu vào repo).
     * Cả hai nơi đều trống nghĩa là chỉ lưu cục bộ, không tải lên.
     */
    fun crashEndpointStored(c: Context): String = sp(c).getString("crash_endpoint", "") ?: ""
    fun setCrashEndpoint(c: Context, v: String) = sp(c).edit().putString("crash_endpoint", v).apply()
    fun crashEndpoint(c: Context): String = crashEndpointStored(c).ifBlank { BuildConfig.CRASH_ENDPOINT }

    /** Bearer Token của Worker, khớp với SECRET_TOKEN trong Worker; cũng hỗ trợ giá trị mặc định tích hợp sẵn */
    fun crashTokenStored(c: Context): String = sp(c).getString("crash_token", "") ?: ""
    fun setCrashToken(c: Context, v: String) = sp(c).edit().putString("crash_token", v).apply()
    fun crashToken(c: Context): String = crashTokenStored(c).ifBlank { BuildConfig.CRASH_TOKEN }

    // --- Nhịp tim đếm thời gian xem (#148: sau khi firmware dọn tiến trình thì bộ đếm dừng, khởi động lại sẽ tính bù khoảng thời gian bị kill) ---
    //
    // Chỉ ghi lại ba đồng hồ khi "đang đếm giờ": giờ thực tế / thời gian bật máy / thời gian tính cả ngủ sâu:
    //  - elapsedRealtime gồm cả ngủ sâu, uptimeMillis không gồm; lấy giá trị nhỏ hơn chính là thời lượng "thiết bị thực sự thức",
    //    như vậy khi tắt màn hình chờ hàng giờ sẽ không bị tính nhầm là thời gian xem;
    //  - Sau khi thiết bị khởi động lại thời gian bật máy sẽ về 0, WatchGap.recoverMs sẽ nhận biết và bỏ qua việc tính bù.

    data class WatchBeat(val active: Boolean, val at: Long, val elapsed: Long, val uptime: Long)

    fun watchBeat(c: Context): WatchBeat? {
        val p = sp(c)
        if (!p.contains("watch_beat_elapsed")) return null
        return WatchBeat(p.getBoolean("watch_beat_active", false), p.getLong("watch_beat_at", 0L),
            p.getLong("watch_beat_elapsed", 0L), p.getLong("watch_beat_uptime", 0L))
    }

    /** Nhịp tim dùng commit đồng bộ: tiến trình có thể bị firmware kill thẳng bất cứ lúc nào, dùng apply chưa kịp ghi ra đĩa sẽ bị mất */
    fun setWatchBeat(c: Context, beat: WatchBeat) = sp(c).edit()
        .putBoolean("watch_beat_active", beat.active).putLong("watch_beat_at", beat.at)
        .putLong("watch_beat_elapsed", beat.elapsed).putLong("watch_beat_uptime", beat.uptime)
        .commit()

    fun clearWatchBeat(c: Context) = sp(c).edit().remove("watch_beat_active").remove("watch_beat_at")
        .remove("watch_beat_elapsed").remove("watch_beat_uptime").commit()
}

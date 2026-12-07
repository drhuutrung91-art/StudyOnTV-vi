package com.studyontv.tv

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONObject

/**
 * Tự kiểm tra "duy trì chạy nền": chỉ đọc trạng thái hệ thống, không xin cấp quyền.
 * Đường dẫn theo từng hãng được dùng chung cho màn hình hướng dẫn quyền khi khởi động và trang phụ huynh, tránh lệch nội dung giữa hai nơi.
 */
object KeepAlive {
    fun ignoringBattery(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return try {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Exception) { false }
    }

    fun notificationsEnabled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            false
        } else if (Build.VERSION.SDK_INT >= 24) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
        } else true
    } catch (_: Exception) { true }

    fun usbDebugging(context: Context): Boolean = globalFlag(context, Settings.Global.ADB_ENABLED)
    fun developerOptions(context: Context): Boolean = globalFlag(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)

    private fun globalFlag(context: Context, key: String): Boolean = try {
        Settings.Global.getInt(context.contentResolver, key, 0) == 1
    } catch (_: Exception) { false }

    fun report(context: Context): JSONObject = JSONObject()
        .put("ignoringBattery", ignoringBattery(context))
        .put("notifications", notificationsEnabled(context))
        .put("usbDebugging", usbDebugging(context))
        .put("developerOptions", developerOptions(context))
        // Tự phục hồi Trợ năng (GuardSync.heal) phụ thuộc quyền ADB một lần này
        .put("writeSecureSettings", GuardSync.hasWriteSecureSettings(context))
        // Một số firmware (như Android 5.1) vẫn từ chối ghi dù đã cấp WRITE_SECURE_SETTINGS
        .put("writeSecureSettingsDenied", GuardSync.isWriteDeniedBySystem)
        .put("autoHealAdb", Prefs.autoHealAdb(context))
        .put("sdk", Build.VERSION.SDK_INT)
        .put("manufacturer", Build.MANUFACTURER)
        .put("brand", Build.BRAND)
        .put("model", Build.MODEL)
        .put("android", Build.VERSION.RELEASE)
        .put("brandTip", brandTip(BuildConfig.FLAVOR == "tv"))

    /** Trả về đường dẫn cài đặt tự khởi chạy theo hãng; cùng một hãng nhưng đường dẫn trên TV và điện thoại sẽ khác nhau. */
    fun brandTip(tv: Boolean): String? {
        val name = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        if (tv) return when {
            name.contains("tcl") -> "TV TCL: Cài đặt → Ứng dụng → Học Trước Xem Sau → Tự khởi động, bật «Cho phép tự khởi động»"
            name.contains("hisense") || name.contains("vidaa") -> "TV Hisense: Cài đặt → Quản lý ứng dụng → Học Trước Xem Sau → Quyền → Cho phép tự khởi động"
            name.contains("skyworth") || name.contains("coocaa") -> "Skyworth / Coocaa: Cài đặt → Ứng dụng → Học Trước Xem Sau → Quyền tự khởi động, đặt thành Cho phép"
            // #141: Một số phiên bản TV HyperOS đã gỡ bỏ hoàn toàn mục "Quản lý ứng dụng", phụ huynh không tìm thấy lối vào
            name.contains("xiaomi") || name.contains("redmi") -> "TV Xiaomi / Redmi: Cài đặt → Ứng dụng → Quản lý ứng dụng → Học Trước Xem Sau, cho phép tự khởi động và đặt chính sách tiết kiệm pin thành «Không giới hạn». Nếu hệ thống mới không có mục «Quản lý ứng dụng» thì không cần tìm: chỉ cần «Dịch vụ kiểm soát» và «Tự khởi động khi bật máy» ở trang này bình thường là được; khi cần chuyển trang hãy nhấn «Mở cài đặt hệ thống» bên dưới"
            name.contains("changhong") -> "TV Changhong: Cài đặt → Quản lý ứng dụng → Học Trước Xem Sau → Cho phép chạy nền"
            name.contains("huawei") || name.contains("honor") -> "Màn hình thông minh Huawei / Honor: Cài đặt → Ứng dụng → Quản lý khởi chạy ứng dụng → Học Trước Xem Sau → Quản lý thủ công, cho phép tất cả"
            name.contains("sony") -> "TV Sony: Cài đặt → Ứng dụng → Học Trước Xem Sau → Pin → Không hạn chế"
            name.contains("samsung") -> "TV Samsung: Cài đặt → Ứng dụng → Học Trước Xem Sau → Pin → Không hạn chế"
            name.contains("lg") -> "TV LG: Cài đặt → Cài đặt chung → Ứng dụng → Học Trước Xem Sau → Pin → Không giới hạn"
            name.contains("philips") -> "TV Philips: Cài đặt → Ứng dụng → Học Trước Xem Sau → Tự khởi động / Chạy nền, đặt thành Cho phép"
            name.contains("sharp") -> "TV Sharp: Cài đặt → Quản lý ứng dụng → Học Trước Xem Sau → Tự khởi động, đặt thành Cho phép"
            name.contains("konka") -> "TV Konka: Cài đặt → Ứng dụng → Học Trước Xem Sau → Tự khởi động, đặt thành Cho phép"
            name.contains("letv") -> "TV Letv: Cài đặt → Quản lý ứng dụng → Học Trước Xem Sau → Tự khởi động, đặt thành Cho phép"
            else -> null
        }
        return when {
            name.contains("xiaomi") || name.contains("redmi") || name.contains("poco") ->
                "Điện thoại Xiaomi / Redmi / POCO: Cài đặt → Cài đặt ứng dụng → Quản lý ứng dụng → Học Trước Xem Sau → Tự khởi động; Chính sách tiết kiệm pin → Không giới hạn"
            name.contains("huawei") || name.contains("honor") ->
                "Điện thoại Huawei / Honor: ① Cài đặt → Ứng dụng → Quản lý khởi chạy ứng dụng → Học Trước Xem Sau → Quản lý thủ công, cho phép tất cả; ② Cài đặt → Pin → Cài đặt pin khác → Luôn duy trì kết nối mạng khi thiết bị ngủ (tránh mất kết nối khi tắt màn hình); ③ Kéo xuống để khóa thẻ ứng dụng trong Đa nhiệm"
            name.contains("oppo") || name.contains("realme") || name.contains("oneplus") ->
                "OPPO / realme / OnePlus: Cài đặt → Ứng dụng → Quản lý tự khởi động → Học Trước Xem Sau; Pin → Cho phép hoạt động nền"
            name.contains("vivo") || name.contains("iqoo") ->
                "vivo / iQOO: Cài đặt → Ứng dụng và quyền → Quản lý quyền → Tự khởi động → Học Trước Xem Sau"
            name.contains("samsung") ->
                "Điện thoại Samsung: Cài đặt → Pin → Giới hạn sử dụng dưới nền → Ứng dụng không bao giờ ngủ, thêm Học Trước Xem Sau"
            name.contains("meizu") ->
                "Điện thoại Meizu: Cài đặt → Quản lý ứng dụng → Quyền → Quản lý nền → Cho phép chạy nền"
            else -> null
        }
    }
}
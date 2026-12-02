package com.studyontv.tv

import android.content.Context

/**
 * Bộ đếm khách quan "tiến trình có bị hệ thống dọn hay không" (#120 TV Redmi liên tục bị tắt trợ năng và bị kill nền).
 *
 * Khi firmware của hãng dọn nền sẽ kill thẳng tiến trình, `onDestroy` không được thực thi, cả dịch vụ trợ năng cũng bị hệ thống tắt theo.
 * Trước đây chỉ có thể đếm từ nhật ký `App start`, trang phụ huynh và phần chẩn đoán không thấy được, trong issue cũng chỉ nghe mô tả lại.
 *
 * Cờ gác dùng `Prefs.serviceRunning`: GateService đặt true ở `onCreate` và đặt false ở `onDestroy`.
 * Nếu khi tiến trình mới khởi động mà cờ vẫn là true thì chứng tỏ tiến trình trước đã không thoát bình thường.
 */
object ProcessHealth {
    private const val FILE = "sotv_process"

    private fun sp(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Số lần tích lũy "tiến trình lần trước không kết thúc bình thường" */
    fun uncleanRestarts(context: Context): Int = sp(context).getInt("unclean", 0)

    /** Gọi một lần ở Application.onCreate ngoài cùng, bắt buộc phải sớm hơn GateService.onCreate */
    fun noteProcessStart(context: Context) {
        try {
            val version = BuildConfig.VERSION_CODE
            val lastVersion = sp(context).getInt("version", version)
            if (Prefs.serviceRunning(context)) {
                if (lastVersion == version) {
                    val count = uncleanRestarts(context) + 1
                    sp(context).edit().putInt("unclean", count).apply()
                    Diag.warn("App", "Lần trước tiến trình kết thúc bất thường (nhiều khả năng bị hệ thống dọn dẹp), tổng cộng $count lần")
                } else {
                    Diag.info("App", "Lần trước tiến trình kết thúc do cập nhật phiên bản ($lastVersion→$version), không tính vào số lần bị dọn dẹp")
                }
                // Trạng thái sống của lượt này sẽ do GateService.onCreate của tiến trình hiện tại đặt lại
                Prefs.setServiceRunning(context, false)
            }
            sp(context).edit().putInt("version", version).apply()
        } catch (e: Exception) { Diag.error("App", "process health check failed", e) }
    }
}

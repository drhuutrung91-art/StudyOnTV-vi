package com.studyontv.tv

import android.annotation.TargetApi
import android.os.Build
import android.os.SystemClock
import java.util.Calendar
import java.util.TimeZone

/**
 * Ngày nghiệp vụ, thời gian và múi giờ người dùng.
 *
 * Mặc định theo múi giờ thiết bị; khi múi giờ thiết bị sai (TV mua nội địa mang ra nước ngoài, giờ hệ thống cố định ở múi giờ Trung Quốc,
 * hoặc phụ huynh xem quy tắc ở múi giờ khác) có thể chỉ định thủ công trong bảng điều khiển phụ huynh "Quy tắc học tập -> Múi giờ".
 * Khung giờ khả dụng, khả dụng cả ngày, đặt lại và thống kê của "hôm nay" đều tính theo múi giờ này.
 */
object DeviceClock {
    enum class Source(val id: String) { NETWORK("network"), SYSTEM("system") }
    data class Reading(val millis: Long, val source: Source)

    fun read(): Reading = read(Build.VERSION.SDK_INT, { NetworkClock.millisOrNull() }, System::currentTimeMillis)

    internal fun read(sdk: Int, networkMillis: () -> Long?, systemMillis: () -> Long): Reading {
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            val millis = networkMillis()
            if (millis != null) return Reading(millis, Source.NETWORK)
        }
        return Reading(systemMillis(), Source.SYSTEM)
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private object NetworkClock {
        fun millisOrNull(): Long? = try {
            SystemClock.currentNetworkTimeClock().millis()
        } catch (_: Exception) {
            null
        }
    }

    /** Tùy chọn trên bảng điều khiển; chuỗi rỗng nghĩa là theo thiết bị */
    val ZONES = listOf(
        "", "UTC", "Asia/Ho_Chi_Minh",
        "Asia/Shanghai", "Asia/Hong_Kong", "Asia/Taipei", "Asia/Tokyo", "Asia/Seoul", "Asia/Singapore", "Asia/Dubai",
        "Europe/London", "Europe/Paris", "Europe/Berlin", "Europe/Moscow",
        "America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Sao_Paulo",
        "Australia/Sydney", "Pacific/Auckland"
    )

    fun setting(store: LocalStore): String = try { store.config().optString("timezone").trim() } catch (_: Exception) { "" }

    /** Cấu hình lưu tên IANA; khi để trống hoặc không nhận diện được thì dùng múi giờ thiết bị */
    fun zone(store: LocalStore): TimeZone {
        val id = setting(store)
        if (id.isEmpty()) return TimeZone.getDefault()
        val zone = TimeZone.getTimeZone(id)
        // getTimeZone không nhận diện được sẽ trả về GMT, không thể vì một id gõ sai mà làm lệch toàn bộ thời gian của người dùng
        return if (zone.id == "GMT" && id != "GMT" && id != "UTC") TimeZone.getDefault() else zone
    }

    fun calendar(store: LocalStore, millis: Long = store.clockReading().millis): Calendar =
        Calendar.getInstance(zone(store)).apply { timeInMillis = millis }

    /** Phía trẻ em hiển thị "Lần khả dụng tiếp theo" theo múi giờ đã cấu hình, tránh lệch với thiết lập của phụ huynh khi múi giờ thiết bị sai */
    fun format(millis: Long, store: LocalStore): String {
        val zone = zone(store)
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale("vi", "VN")).apply { timeZone = zone }
            .format(java.util.Date(millis))
        // Hôm nay và ngày mai nói "Hôm nay / Ngày mai" để trẻ không phải tự quy đổi ngày (Issue #147)
        val now = calendar(store)
        val target = Calendar.getInstance(zone).apply { timeInMillis = millis }
        if (sameDay(now, target)) return "Hôm nay $time"
        now.add(Calendar.DATE, 1)
        if (sameDay(now, target)) return "Ngày mai $time"
        return java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("vi", "VN")).apply { timeZone = zone }
            .format(java.util.Date(millis))
    }

    private fun sameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    /** Dùng hiển thị trên bảng điều khiển: múi giờ đang có hiệu lực và độ lệch UTC, ví dụ "Asia/Shanghai (UTC+08:00)" */
    fun describe(store: LocalStore, millis: Long = store.clockReading().millis): String {
        val zone = zone(store)
        val offset = zone.getOffset(millis)
        val sign = if (offset < 0) "-" else "+"
        val minutes = Math.abs(offset) / 60000
        return "%s (UTC%s%02d:%02d)".format(zone.id, sign, minutes / 60, minutes % 60)
    }
}

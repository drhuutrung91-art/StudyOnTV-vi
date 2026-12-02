package com.studyontv.tv

import android.content.Context
import org.json.JSONObject

/**
 * Kiểm tra nhanh màn hình khóa nhiều bé (chỉ chạy trên thiết bị thử nghiệm):
 * `adb shell am instrument -w -e children 1 <runner>`
 *
 * Tạo hồ sơ bé thứ hai và đặt hạn mức trong ngày về 0 để trang học tập dừng ở màn hình khóa "Hết giờ".
 * Sau đó chạy thủ công `am start` màn hình chính và chụp ảnh để xác nhận màn hình khóa liệt kê theo từng bé "Bắt đầu học · Tên".
 * Chỉ sửa đổi dữ liệu riêng của thiết bị thử nghiệm.
 */
object ChildrenProbe {
    fun run(context: Context): String = StringBuilder().also { out ->
        DeviceRuntime.ensure(context)
        val store = DeviceRuntime.store
        val engine = DeviceRuntime.learning
        val names = (0 until store.children().length()).map { store.children().getJSONObject(it).getString("name") }
        if ("Bé Lan" !in names) store.createChild("Bé Lan")
        if ("Bé Minh" !in names) store.createChild("Bé Minh")
        engine.saveConfig(JSONObject().put("allDay", true).put("scheduleMode", "allow")
            .put("dailyLimitEnabled", true).put("dailyMinutes", 40).put("roundsLimitEnabled", true))
        store.set("remote_override", "")
        store.set("active_round", "")
        store.set("credit_ms", "0")
        store.set("free_quota_ms", "0")
        store.set("boot_quota_ms", "0")
        store.set("used_ms", "0")
        val status = engine.status()
        out.append("reason=${status.optString("reason")} active=${store.activeChild()}\n")
        out.append("children=").append(store.children().toString()).append('\n')
    }.toString()
}

package com.studyontv.tv

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject

/** Cơ sở dữ liệu độc lập và bộ đếm khởi động kiểm soát được, không sửa quy tắc hay cài đặt hệ thống của thiết bị thật. */
object RemoteOverrideRegression {
    fun run(context: Context) {
        val name = "remote-override-regression.db"
        context.deleteDatabase(name)
        var boot = 41
        var elapsed = SystemClock.elapsedRealtime()
        var uptime = elapsed
        var isTv = true
        fun openStore() = LocalStore(context, name, readBootCount = { boot })
        var store = openStore()
        fun engine() = LearningEngine(
            store = store,
            isTvDevice = { isTv },
            elapsedRealtime = { elapsed },
            uptimeMillis = { uptime }
        )
        fun rejected(block: () -> Unit) {
            try { block(); error("invalid remote override accepted") } catch (_: IllegalArgumentException) { }
        }
        try {
            var learning = engine()
            learning.saveConfig(JSONObject().put("supervisionEnabled", true).put("allDay", true)
                .put("dailyFreeMinutes", 0).put("bootFreeMinutes", 0).put("restEnabled", false))
            learning.awake(true)
            learning.remote("credit", 10, "test")
            val balance = learning.status().getLong("remainingSeconds")
            val used = learning.status().getDouble("usedMinutes")
            val status = learning.remote("unlock", 0, "test", untilShutdown = true)
            check(status.getBoolean("free") && status.getBoolean("canExit"))
            check(status.getJSONObject("override").getBoolean("untilShutdown"))
            check(status.getJSONObject("override").getLong("remainingSeconds") == -1L)
            learning.consume(5000)
            check(learning.status().getLong("remainingSeconds") == balance)
            check(learning.status().getDouble("usedMinutes") == used) { "Mở khóa đến lần tắt máy này không trừ số dư và thời lượng đã dùng" }

            // Đang xem trên TV mà ứng dụng/CSDL khởi tạo lại (màn hình vẫn sáng) thì vẫn giữ trạng thái mở khóa
            store.close()
            store = openStore()
            learning = engine()
            check(learning.status().optJSONObject("override")?.getBoolean("untilShutdown") == true) { "Khởi tạo lại ứng dụng/CSDL khi TV sáng màn hình phải giữ mở khóa" }

            // TV tắt màn hình chờ bằng điều khiển (STR ngủ giả, boot_count không đổi) rồi đánh thức phải khôi phục quy tắc, bao gồm cả bé chưa kích hoạt
            val siblingForStandby = store.createChild("Bé cách ly chờ").getString("id")
            learning.switchChild(siblingForStandby)
            learning.remote("unlock", 0, "test", untilShutdown = true)
            learning.switchChild(LocalStore.DEFAULT_CHILD)
            learning.awake(false)
            learning.awake(true)
            check(learning.status().optJSONObject("override") == null && !learning.status().getBoolean("free")) { "TV tắt màn hình chờ bằng điều khiển rồi bật lại phải khôi phục quy tắc" }
            learning.switchChild(siblingForStandby)
            check(learning.status().optJSONObject("override") == null) { "Sau khi TV tắt màn hình chờ, mở khóa đến lần tắt máy của bé chưa kích hoạt cũng phải hết hiệu lực" }
            learning.switchChild(LocalStore.DEFAULT_CHILD)

            // Trong lúc TV tắt màn hình, tiến trình bị giết bỏ lỡ broadcast nhưng có ngủ sâu STR (elapsed - uptime tăng >= 2s) phải khôi phục quy tắc
            learning.remote("unlock", 0, "test", untilShutdown = true)
            elapsed += 5_000L // uptime đứng yên, mô phỏng 5s ngủ sâu
            check(learning.status().optJSONObject("override") == null) { "Sau khi TV ngủ sâu STR phải khôi phục quy tắc" }
            uptime = elapsed

            // Trên điện thoại/máy tính bảng, chờ tắt màn hình thông thường vẫn giữ mở khóa, chỉ khởi động lại/mất điện thật mới khôi phục quy tắc
            isTv = false
            learning = engine()
            learning.remote("unlock", 0, "test", untilShutdown = true)
            learning.awake(false)
            learning.awake(true)
            check(learning.status().optJSONObject("override")?.getBoolean("untilShutdown") == true) { "Điện thoại/máy tính bảng thức dậy từ chế độ chờ không được kết thúc mở khóa" }
            isTv = true
            learning = engine()
            learning.remote("cancel", 0, "test")
            learning.remote("unlock", 0, "test", untilShutdown = true)

            val original = store.get("remote_override")
            val persisted = JSONObject(original)
            check(persisted.getLong("until") < 0 && persisted.getLong("untilElapsed") < 0) {
                "Ứng dụng phiên bản cũ không được đọc bản ghi này thành mở khóa vô thời hạn"
            }
            rejected { learning.remote("lock", 0, "test", untilShutdown = true) }
            rejected { learning.remote("unlock", 30, "test", untilShutdown = true) }
            rejected { learning.remote("cancel", 0, "test", untilShutdown = true) }
            check(store.get("remote_override") == original) { "Yêu cầu không hợp lệ không được ghi đè mở khóa hiện tại" }
            boot = -1
            rejected { learning.remote("unlock", 0, "test", untilShutdown = true) }
            check(store.get("remote_override") == original)
            check(learning.status().optJSONObject("override") == null) { "Khi không đọc được bộ đếm khởi động phải khôi phục quy tắc" }

            boot = 41
            learning.remote("unlock", 0, "test", untilShutdown = true)
            boot++ // Mô phỏng mất điện/khởi động lại mà không có bất kỳ broadcast tắt hay bật máy nào.
            learning = engine()
            check(learning.status().optJSONObject("override") == null && store.get("remote_override").isEmpty())
            check(!learning.status().getBoolean("free")) { "Lần khởi động sau phải khôi phục quy tắc" }
            learning.remote("unlock", 0, "test", untilShutdown = true)
            val sibling = store.createChild("Bé khác").getString("id")
            learning.switchChild(sibling)
            learning.remote("unlock", 0, "test", untilShutdown = true)
            boot++
            check(learning.status().optJSONObject("override") == null)
            learning.switchChild(LocalStore.DEFAULT_CHILD)
            check(learning.status().optJSONObject("override") == null) { "Mở khóa cũ của bé chưa kích hoạt cũng không thể sống lại qua lần khởi động" }

            learning.remote("unlock", 0, "test", untilShutdown = true)
            val future = JSONObject(store.get("remote_override")).put("atElapsed", elapsed + 60000)
            store.set("remote_override", future.toString())
            check(learning.status().optJSONObject("override") == null) { "Khôi phục quy tắc khi đồng hồ đơn điệu bị lùi" }
            learning.remote("unlock", 0, "test", untilShutdown = true)
            learning.remote("cancel", 0, "test")
            check(learning.status().optJSONObject("override") == null) { "Phụ huynh có thể hủy trước hạn" }
            learning.remote("unlock", 0, "test", untilShutdown = true)
            check(learning.remote("lock", 30, "test").getString("reason") == "locked")
            learning.remote("unlock", 30, "test")
            check(learning.status().optJSONObject("override")?.optBoolean("untilShutdown") == false)
            check(learning.status().optJSONObject("override")!!.getLong("remainingSeconds") in 1..1800)
            rejected { learning.remote("unlock", 0, "test") }
            learning.remote("lock", 0, "test")
            check(learning.status().optJSONObject("override")!!.getLong("remainingSeconds") == -1L) { "Tạm dừng liên tục tương thích hành vi cũ" }
            learning.remote("indefinite", 0, "test")
            boot++
            check(learning.status().optJSONObject("override")?.getString("mode") == "indefinite") { "Tắt quản lý vô thời hạn vẫn có hiệu lực qua lần khởi động lại" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }
}

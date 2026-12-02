package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Hồi quy Issue #112 "Quản lý mốc thời gian tùy chỉnh": khung giờ học trực tuyến (tự do / tính vào hạn mức) + khung giờ miễn trừ cho người lớn.
 *
 * Bao phủ: ranh giới phút, qua nửa đêm, nhiều ngày, free không trừ thời lượng, counted đổi giới hạn hằng ngày mà không xóa used_ms,
 * miễn trừ ưu tiên hơn học trực tuyến, cấu hình cũ (timePoints trống / hoàn toàn không có các khóa này) không hồi quy, và kiểm tra khi lưu.
 */
object TimePointsRegression {
    private fun point(id: String, name: String, days: List<Int>, start: String, end: String,
                      mode: String = "free", dailyMinutes: Int? = null): JSONObject {
        val item = JSONObject().put("id", id).put("name", name).put("days", JSONArray(days))
            .put("start", start).put("end", end).put("mode", mode)
        if (dailyMinutes != null) item.put("dailyMinutes", dailyMinutes)
        return item
    }

    private fun exempt(id: String, name: String, days: List<Int>, start: String, end: String): JSONObject =
        JSONObject().put("id", id).put("name", name).put("days", JSONArray(days)).put("start", start).put("end", end)

    /** 0 = Thứ 2 ... 6 = Chủ nhật -> SUNDAY=1 ... SATURDAY=7 của Calendar. */
    private fun at(day: Int, hour: Int, minute: Int): Calendar = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_WEEK, ((day + 1) % 7) + 1)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun m(value: String): Int = TimePointsMath.minutes(value) ?: error("Định dạng giờ kiểm thử không đúng: $value")

    fun run(context: Context) {
        android.util.Log.i("SOTVRegression", "TimePointsRegression start")
        boundaries()
        val name = "time-points-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.status()   // Khởi tạo sẵn "hôm nay", để phía sau sửa thẳng used_ms / credit_ms không bị reset khi sang ngày
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0)
                .put("dailyLimitEnabled", true).put("roundsLimitEnabled", false)
                .put("restEnabled", false).put("allDay", true).put("scheduleMode", "allow"))

            freeWindow(engine, store)
            countedWindow(engine, store)
            exemptWins(engine, store)
            legacyConfig(engine, store)
            validation(store)
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
        android.util.Log.i("SOTVRegression", "TimePointsRegression PASS: boundaries/free/counted/exempt/legacy/validation")
    }

    /** Ranh giới hàm thuần túy: 18:59 không trúng, 19:00 / 20:14 trúng, 20:15 không trúng; qua nửa đêm và nhiều ngày. */
    private fun boundaries() {
        val school = setOf(0, 2, 4)                        // Thứ 2, 4, 6
        val start = m("19:00")
        val end = m("20:15")
        check(!TimePointsMath.hits(school, start, end, 0, m("18:59"))) { "18:59 không được trúng 19:00–20:15" }
        check(TimePointsMath.hits(school, start, end, 0, m("19:00"))) { "19:00 phải trúng (đóng trái)" }
        check(TimePointsMath.hits(school, start, end, 0, m("20:14"))) { "20:14 phải trúng (chính xác đến phút)" }
        check(!TimePointsMath.hits(school, start, end, 0, m("20:15"))) { "20:15 không được trúng (mở phải)" }
        check(TimePointsMath.hits(school, start, end, 2, m("19:30"))) { "Thứ 4 có học" }
        check(TimePointsMath.hits(school, start, end, 4, m("19:30"))) { "Thứ 6 có học" }
        check(!TimePointsMath.hits(school, start, end, 1, m("19:30"))) { "Thứ 3 không có học" }
        check(!TimePointsMath.hits(school, start, end, 6, m("19:30"))) { "Chủ nhật không có học" }

        val night = setOf(2)                               // Thứ 4 23:30–00:30
        val nightStart = m("23:30")
        val nightEnd = m("00:30")
        check(TimePointsMath.hits(night, nightStart, nightEnd, 2, m("23:45"))) { "23:45 trúng cửa sổ qua nửa đêm" }
        check(TimePointsMath.hits(night, nightStart, nightEnd, 3, m("00:10"))) { "Sau nửa đêm 00:10 vẫn thuộc cửa sổ Thứ 4" }
        check(!TimePointsMath.hits(night, nightStart, nightEnd, 3, m("12:00"))) { "12:00 không trúng" }
        check(!TimePointsMath.hits(night, nightStart, nightEnd, 2, m("00:10"))) { "00:10 Thứ 4 thuộc cửa sổ tối Thứ 3" }
        check(!TimePointsMath.hits(night, nightStart, nightEnd, 3, m("00:30"))) { "00:30 là thời điểm kết thúc, không trúng" }
        check(!TimePointsMath.hits(night, nightStart, nightEnd, 3, m("23:29")))
        check(!TimePointsMath.hits(school, start, start, 0, start)) { "Bắt đầu bằng kết thúc coi như cửa sổ rỗng" }
    }

    /** Học trực tuyến free: status().free=true, reason rỗng, consume() không trừ used_ms. */
    private fun freeWindow(engine: LearningEngine, store: LocalStore) {
        engine.saveConfig(JSONObject().put("timePoints", JSONArray()
            .put(point("tp_math", "Toán trực tuyến", listOf(2), "19:00", "20:15", "free"))))
        store.set("used_ms", "0")
        store.set("credit_ms", (20 * 60000L).toString())
        engine.now = { at(2, 19, 30) }
        val st = engine.status()
        check(st.getBoolean("free")) { "Khung giờ học trực tuyến free thì status().free phải là true" }
        check(st.getString("reason").isEmpty()) { "Khung giờ học trực tuyến free không được có lý do khóa" }
        val active = st.getJSONObject("activePoint")
        check(active.getString("name") == "Toán trực tuyến" && active.getString("mode") == "free" && active.getString("until") == "20:15") {
            "activePoint phải trả về tên / mục đích / giờ kết thúc, thực tế $active"
        }
        engine.consume(5000)
        check(engine.status().getDouble("usedMinutes") == 0.0) { "Khung giờ học trực tuyến tự do không trừ thời lượng" }
        check(store.get("credit_ms") == (20 * 60000L).toString()) { "Khung giờ học trực tuyến tự do không trừ số dư" }

        // Ngoài khung giờ quay lại logic trừ giờ bình thường
        engine.now = { at(2, 21, 0) }
        val after = engine.status()
        check(!after.getBoolean("free") && after.isNull("activePoint")) { "Sau khi rời khung giờ học trực tuyến free phải khôi phục bình thường" }
        engine.consume(5000)
        check(engine.status().getDouble("usedMinutes") > 0.0) { "Sau khi rời khung giờ tự do phải tiếp tục tính giờ" }
    }

    /** Học trực tuyến counted: giới hạn hằng ngày đổi thành số phút của khung giờ; rời đi thì khôi phục; không xóa used_ms. */
    private fun countedWindow(engine: LearningEngine, store: LocalStore) {
        engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("timePoints", JSONArray()
            .put(point("tp_en", "Tiếng Anh online", listOf(2), "17:00", "18:40", "counted", 60))))
        engine.status()
        store.set("used_ms", (10 * 60000L).toString())
        store.set("credit_ms", (60 * 60000L).toString())

        engine.now = { at(2, 17, 30) }
        val inside = engine.status()
        check(!inside.getBoolean("free")) { "Khung giờ học trực tuyến counted vẫn tính giờ bình thường" }
        check(inside.getDouble("todayLimitMinutes") == 60.0) { "Trong khung giờ counted, giới hạn hằng ngày phải là 60 phút của khung giờ đó, thực tế ${inside.getDouble("todayLimitMinutes")}" }
        check(inside.getDouble("usedMinutes") == 10.0)
        check(inside.getJSONObject("activePoint").getString("mode") == "counted")
        check(inside.getJSONObject("activePoint").getString("until") == "18:40")

        store.set("used_ms", (55 * 60000L).toString())
        check(engine.status().getLong("remainingSeconds") == 300L) { "Giới hạn counted 60 phút, đã dùng 55 phút -> chỉ còn 5 phút" }

        engine.now = { at(2, 12, 0) }
        val outside = engine.status()
        check(outside.getDouble("todayLimitMinutes") == 40.0) { "Sau khi rời khung giờ học trực tuyến phải khôi phục giới hạn hằng ngày của config" }
        check(outside.getDouble("usedMinutes") == 55.0) { "Chuyển giới hạn không được xóa used_ms về 0" }
        check(outside.getLong("remainingSeconds") == 0L) { "Quay về giới hạn 40 phút mà đã dùng 55 phút -> không còn dư" }
        check(outside.isNull("activePoint"))

        store.set("used_ms", (10 * 60000L).toString())
    }

    /** Cửa sổ miễn trừ ưu tiên hơn học trực tuyến: khi trùng nhau thì activePoint.mode = exempt và free. */
    private fun exemptWins(engine: LearningEngine, store: LocalStore) {
        engine.saveConfig(JSONObject()
            .put("timePoints", JSONArray().put(point("tp_math2", "Toán trực tuyến", listOf(2), "19:00", "20:15", "counted", 30)))
            .put("exemptWindows", JSONArray().put(exempt("ex_1", "Phụ huynh xem phim", listOf(2), "19:10", "21:00"))))
        engine.now = { at(2, 19, 30) }
        val st = engine.status()
        val active = st.getJSONObject("activePoint")
        check(active.getString("mode") == "exempt") { "Cửa sổ miễn trừ phải ưu tiên hơn học trực tuyến, thực tế ${active.getString("mode")}" }
        check(active.getString("name") == "Phụ huynh xem phim")
        check(st.getBoolean("free")) { "Khung giờ miễn trừ cho người lớn không trừ thời lượng" }
        val used = st.getDouble("usedMinutes")
        engine.consume(5000)
        check(engine.status().getDouble("usedMinutes") == used) { "Khung giờ miễn trừ cho người lớn không trừ thời lượng" }

        // Ngoài cửa sổ miễn trừ, trong khung giờ học trực tuyến -> quay lại giới hạn counted của học trực tuyến
        engine.now = { at(2, 19, 5) }
        val counted = engine.status()
        check(counted.getJSONObject("activePoint").getString("mode") == "counted")
        check(counted.getDouble("todayLimitMinutes") == 30.0)

        // Phụ huynh tạm dừng (remote_override) có độ ưu tiên cao nhất: trong khung giờ miễn trừ cũng phải khóa
        engine.now = { at(2, 19, 30) }
        engine.remote("lock", 30, "test")
        val locked = engine.status()
        check(!locked.getBoolean("free") && locked.getString("reason") == "locked") { "Phụ huynh tạm dừng phải ưu tiên hơn cửa sổ miễn trừ" }
        engine.remote("cancel", 0, "test")
        check(engine.status().getBoolean("free"))
        engine.saveConfig(JSONObject().put("timePoints", JSONArray()).put("exemptWindows", JSONArray()))
        store.set("used_ms", "0")
    }

    /** Hồi quy cấu hình cũ: khi timePoints / exemptWindows trống hoặc không tồn tại, hành vi giống trước khi sửa. */
    private fun legacyConfig(engine: LearningEngine, store: LocalStore) {
        engine.saveConfig(JSONObject().put("scheduleMode", "allow").put("allDay", false)
            .put("weekSlots", JSONArray(List(7) { "0".repeat(48) })))
        engine.now = { at(2, 12, 0) }
        val blocked = engine.status()
        check(!blocked.getBoolean("free") && blocked.getString("reason") == "schedule") { "Khi weekSlots toàn rỗng vẫn phải báo ngoài khung giờ khả dụng" }
        check(blocked.isNull("activePoint")) { "Khi không có mốc thời gian phải trả về activePoint=null" }

        engine.saveConfig(JSONObject().put("scheduleMode", "control"))
        check(engine.status().getBoolean("free")) { "Ở chế độ control ngoài khung giờ vẫn tự do (không hồi quy)" }

        // Cấu hình cũ hoàn toàn không có hai khóa này: mặc định mảng rỗng, tương đương hành vi cũ
        store.set("config", JSONObject().put("dailyMinutes", 40).put("allDay", true).put("scheduleMode", "allow").toString())
        val config = store.config()
        check(config.getJSONArray("timePoints").length() == 0) { "Cấu hình cũ phải bổ sung timePoints rỗng" }
        check(config.getJSONArray("exemptWindows").length() == 0) { "Cấu hình cũ phải bổ sung exemptWindows rỗng" }
        engine.now = { at(2, 12, 0) }
        check(!engine.status().getBoolean("free")) { "Mốc thời gian rỗng không được tự ý mở khung giờ tự do" }
        check(engine.status().isNull("activePoint"))
    }

    private fun validation(store: LocalStore) {
        fun rejects(input: JSONObject, hint: String) {
            try {
                store.saveConfig(input)
                error("Phải từ chối: $hint")
            } catch (_: IllegalArgumentException) { }
        }

        val good = point("tp_ok", "Toán trực tuyến", listOf(0, 2, 4), "19:00", "20:15", "counted", 60)
        val saved = store.saveConfig(JSONObject().put("timePoints", JSONArray().put(good))
            .put("exemptWindows", JSONArray().put(exempt("ex_ok", "Phụ huynh xem phim", listOf(5, 6), "21:30", "23:10"))))
        val stored = saved.getJSONArray("timePoints").getJSONObject(0)
        check(stored.getString("id") == "tp_ok" && stored.getString("name") == "Toán trực tuyến")
        check(stored.getJSONArray("days").length() == 3 && stored.getString("mode") == "counted" && stored.getInt("dailyMinutes") == 60)
        check(stored.getString("start") == "19:00" && stored.getString("end") == "20:15")
        val storedExempt = saved.getJSONArray("exemptWindows").getJSONObject(0)
        check(storedExempt.getString("id") == "ex_ok" && !storedExempt.has("mode")) { "Cửa sổ miễn trừ không cần mode" }

        // Tự động tạo khi thiếu id
        val generated = store.saveConfig(JSONObject().put("timePoints", JSONArray().put(point("", "Học tạm", listOf(1), "08:00", "08:45"))))
            .getJSONArray("timePoints").getJSONObject(0)
        check(generated.getString("id").startsWith("tp_")) { "Khi thiếu id phải tạo id có tiền tố tp_" }
        // Lọc trùng thứ trong tuần
        val dedup = store.saveConfig(JSONObject().put("timePoints", JSONArray().put(point("tp_d", "Lọc trùng", listOf(1, 1, 3), "08:00", "08:45"))))
            .getJSONArray("timePoints").getJSONObject(0)
        check(dedup.getJSONArray("days").length() == 2)

        val tooMany = JSONArray()
        repeat(51) { tooMany.put(point("tp_$it", "Tiết $it", listOf(0), "19:00", "20:00")) }
        rejects(JSONObject().put("timePoints", tooMany), "Vượt quá 50 khung giờ học trực tuyến")
        val manyExempt = JSONArray()
        repeat(51) { manyExempt.put(exempt("ex_$it", "Đoạn $it", listOf(0), "19:00", "20:00")) }
        rejects(JSONObject().put("exemptWindows", manyExempt), "Vượt quá 50 khung giờ miễn trừ")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tên tiết học vượt quá hai mươi ký tự", listOf(0), "19:00", "20:00"))), "Tên vượt quá 20 ký tự")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "  ", listOf(0), "19:00", "20:00"))), "Tên rỗng")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:60", "20:00"))), "Phút vượt giới hạn")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:00", "19:00"))), "Bắt đầu bằng kết thúc")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", emptyList(), "19:00", "20:00"))), "Chưa chọn thứ trong tuần")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(7), "19:00", "20:00"))), "Thứ trong tuần vượt giới hạn")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:00", "20:00", "unknown"))), "Mục đích không xác định")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:00", "20:00", "counted"))), "Tính vào hạn mức thiếu số phút")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:00", "20:00", "counted", 0))), "Tính vào hạn mức 0 phút")
        rejects(JSONObject().put("timePoints", JSONArray().put(point("tp_x", "Tiết", listOf(0), "19:00", "20:00", "counted", 481))), "Tính vào hạn mức 481 phút")
        rejects(JSONObject().put("exemptWindows", JSONArray().put(exempt("ex_x", "Xem phim", listOf(0), "25:00", "26:00"))), "Thời gian không hợp lệ ở khung giờ miễn trừ")

        // Lưu thất bại không được làm bẩn cấu hình hiện có
        check(store.config().getJSONArray("timePoints").length() == 1) { "Khi kiểm tra thất bại không được sửa các mốc thời gian đã lưu" }
        // Lưu không mang các khóa này (trang khác sửa cài đặt) không được xóa mất mốc thời gian
        store.saveConfig(JSONObject().put("dailyMinutes", 45))
        check(store.config().getJSONArray("timePoints").length() == 1) { "Sau khi lưu cài đặt khác thì mốc thời gian phải được giữ lại" }
        check(store.config().getJSONArray("exemptWindows").length() == 1)
        // Truyền tường minh mảng rỗng có thể xóa sạch
        check(store.saveConfig(JSONObject().put("timePoints", JSONArray()).put("exemptWindows", JSONArray()))
            .getJSONArray("timePoints").length() == 0)
    }
}

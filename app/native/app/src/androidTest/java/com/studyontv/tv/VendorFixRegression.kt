package com.studyontv.tv

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject

/**
 * Kiểm thử hồi quy cho các bug được xác định là lỗi của chúng ta trong vòng "Phân tích vấn đề hãng thiết bị" (docs/vendor-issues-analysis.md):
 *
 *  #17 Vùng chết nghỉ bắt buộc + mất hiệu lực im lặng khi không có quyền -> bảng điều khiển hiển thị còn thời gian nhưng không trừ được một mili-giây nào
 *  #93 Nhận diện tiền cảnh rơi về chính mình / tên gói cũ -> exempt() luôn đúng, tính giờ và chặn cùng mất hiệu lực
 *  #92 Changhong "đã bật cửa sổ nổi nhưng vẫn báo chưa bật" -> chỉ tin Settings.canDrawOverlays, không bao giờ addView thật
 *
 * Chỉ dùng cơ sở dữ liệu độc lập (chạy xong xóa), không chạm bộ đề gia đình, cũng không phụ thuộc thư viện kiểm thử bên thứ ba.
 * Điểm vào: do [RegressionInstrumentation] gọi `VendorFixRegression.run(targetContext)`.
 */
object VendorFixRegression {
    fun run(context: Context) {
        restNoDeadZone(context)
        restConfigToggle(context)
        feedbackNoContradiction(context)
        foregroundNeverSelf(context)
        overlayProbe(context)
        diagnostics(context)
    }

    // ------------------------------------------------------------------ #17 Vùng chết nghỉ ngơi

    private fun drain(engine: LearningEngine, store: LocalStore, calls: Int = 120): Long {
        var total = 0L
        repeat(calls) {
            val before = store.get("used_ms").toLongOrNull() ?: 0L
            engine.consume(1000)
            val after = store.get("used_ms").toLongOrNull() ?: 0L
            if (after == before) return total
            total += after - before
        }
        return total
    }

    private fun expire(store: LocalStore, key: String) {
        store.set(key, JSONObject().put("boot", -1).put("atElapsed", 0)
            .put("untilElapsed", SystemClock.elapsedRealtime() - 1).put("until", 0).toString())
    }

    /**
     * Hạn mức hiển thị của status() phải bằng hạn mức thực sự trừ được của consume(), và không được xuất hiện
     * vùng chết `beforeRest()==0 && restLeft()==0` (#17: hiển thị còn thời gian, mãi không giảm).
     */
    private fun checkNoContradiction(engine: LearningEngine, store: LocalStore, label: String) {
        val status = engine.status()
        val reason = status.getString("reason")
        val rest = status.getLong("restSeconds")
        val reported = (status.getLong("remainingSeconds") + status.getLong("freeQuotaSeconds")) * 1000
        val calls = 120
        val drained = drain(engine, store, calls)
        val capped = drained >= calls * 1000L     // Trừ tới giới hạn kiểm thử mà chưa hết: không cần so sánh chính xác
        if (rest > 0) {
            check(reason == "rest") { "$label: Đang nghỉ ngơi thì reason phải là rest, thực tế là $reason ($status)" }
            check(reported == 0L) { "$label: Đang nghỉ ngơi không được hiển thị hạn mức có thể trừ nữa: hiển thị ${reported}ms, mâu thuẫn với tiêu chí consume()" }
            check(drained == 0L) { "$label: Đang nghỉ ngơi không được trừ thời lượng nữa, thực tế đã trừ ${drained}ms" }
        } else {
            check(reason != "rest") { "$label: Không nghỉ ngơi mà lại báo reason=rest (trạng thái rest và rest_deadline không khớp)" }
            check(drained <= reported + 1000) { "$label: Thực tế trừ $drained ms, nhiều hơn $reported ms hiển thị trên bảng điều khiển" }
            if (!capped) check(reported - drained <= 1000) {
                "$label: Bảng điều khiển hiển thị ${reported}ms nhưng chỉ trừ được $drained ms -- đây chính là vùng chết \"có số dư nhưng không trừ được\" của #17"
            }
            if (reported > 0) check(drained > 0) { "$label: Bảng điều khiển hiển thị còn ${reported}ms, nhưng không trừ nổi một mili-giây nào (vùng chết #17)" }
        }
    }

    private fun restNoDeadZone(context: Context) {
        val name = "vendor-fix-rest.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0)
                .put("dailyLimitEnabled", true).put("allDay", true).put("scheduleMode", "allow")
                .put("roundsLimitEnabled", false).put("restEnabled", true)
                .put("restWatchMinutes", 40).put("restMinutes", 10))
            engine.remote("credit", 30, "regression")
            check(store.get("rest_watched_ms").isEmpty() || store.get("rest_watched_ms") == "0")
            // Trừ bình thường 1 phút thời lượng xem (ngưỡng vẫn là 40 phút, chưa vào nghỉ ngơi)
            repeat(12) { engine.consume(5000) }
            check(store.get("rest_watched_ms") == "60000") { "Điều kiện tiên quyết: phải đã tích lũy 1 phút thời lượng xem, thực tế ${store.get("rest_watched_ms")}" }
            check(engine.status().getLong("restSeconds") == 0L)

            // Phụ huynh chỉnh restWatchMinutes từ 40 xuống 1: thời lượng xem đã chạm ngưỡng nhưng chưa có rest_deadline
            // -> Mã cũ ở đây beforeRest()==0 và restLeft()==0, không trừ nổi 1 mili-giây (vùng chết #17)
            engine.saveConfig(JSONObject().put("restWatchMinutes", 1))
            val due = engine.status()
            check(due.getString("reason") == "rest") {
                "#17: Đạt ngưỡng nhưng chưa có bản ghi nghỉ ngơi phải vào nghỉ ngay, thực tế reason=${due.getString("reason")} ($due)"
            }
            check(due.getLong("restSeconds") > 0) { "#17: Sau khi tự phục hồi vùng chết phải đưa ra restSeconds>0" }
            check(store.get("rest_deadline").isNotEmpty()) { "#17: Sau khi tự phục hồi vùng chết phải ghi rest_deadline" }
            checkNoContradiction(engine, store, "Giảm ngưỡng (tự phục hồi vùng chết)")

            // Sang ngày mới: khi vẫn đang nghỉ ngơi không được vì reset qua ngày mà xuất hiện "hiển thị có số dư nhưng không trừ được" hoặc nghỉ ma
            store.set("usage_day", "0")
            checkNoContradiction(engine, store, "Sang ngày mới")
            check(engine.status().getLong("restSeconds") > 0) { "Sang ngày mới không được làm mất kỳ nghỉ đang diễn ra (sẽ thành \"hiển thị có số dư nhưng đứng im\")" }

            // Sau khi hết thời gian nghỉ phải trừ giờ bình thường được (reset sang ngày mới đã xóa số dư về 0, cấp lại một ít thời gian thưởng)
            expire(store, "rest_deadline")
            engine.remote("credit", 20, "regression")
            val recovered = engine.status()
            check(recovered.getLong("restSeconds") == 0L) { "Sau khi hết nghỉ ngơi restSeconds phải về 0" }
            check(store.get("rest_watched_ms") == "0") { "Sau khi hết nghỉ ngơi thời lượng xem phải về 0 (nếu không sẽ lập tức vào nghỉ lại)" }
            val usedBefore = store.get("used_ms").toLongOrNull() ?: 0L
            engine.consume(5000)
            check((store.get("used_ms").toLongOrNull() ?: 0L) > usedBefore) { "#17: Sau khi hết nghỉ ngơi phải trừ giờ bình thường được" }
            checkNoContradiction(engine, store, "Khôi phục sau khi hết nghỉ ngơi")

            // Tăng ngưỡng lên: không được tự nhiên vào nghỉ ngơi, số dư vẫn phải trừ được
            expire(store, "rest_deadline")
            engine.saveConfig(JSONObject().put("restWatchMinutes", 40))
            check(engine.status().getLong("restSeconds") == 0L) { "Sau khi tăng ngưỡng không được còn sót nghỉ ngơi" }
            checkNoContradiction(engine, store, "Tăng ngưỡng")
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun restConfigToggle(context: Context) {
        val name = "vendor-fix-rest-toggle.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0)
                .put("dailyLimitEnabled", true).put("allDay", true).put("scheduleMode", "allow")
                .put("roundsLimitEnabled", false).put("restEnabled", true)
                .put("restWatchMinutes", 1).put("restMinutes", 5))
            engine.remote("credit", 30, "regression")
            repeat(12) { engine.consume(5000) }
            check(engine.status().getString("reason") == "rest") { "Điều kiện tiên quyết: xem đủ 1 phút phải vào nghỉ ngơi" }

            // Tắt nghỉ ngơi: không được để lại nghỉ ma, cũng không được để lại vùng chết
            engine.saveConfig(JSONObject().put("restEnabled", false))
            val off = engine.status()
            check(off.getLong("restSeconds") == 0L) { "Sau khi tắt nghỉ ngơi không được còn sót restSeconds" }
            check(store.get("rest_deadline").isEmpty()) { "Sau khi tắt nghỉ ngơi phải xóa rest_deadline" }
            check(store.get("rest_watched_ms") == "0") { "Sau khi tắt nghỉ ngơi phải xóa thời lượng xem" }
            checkNoContradiction(engine, store, "Tắt restEnabled")

            // Bật lại: thời lượng xem đã về 0, không được lập tức vào nghỉ lại
            engine.saveConfig(JSONObject().put("restEnabled", true))
            check(engine.status().getLong("restSeconds") == 0L) { "Sau khi bật lại nghỉ ngơi không được lập tức vào nghỉ (thời lượng xem đã về 0)" }
            checkNoContradiction(engine, store, "Bật lại restEnabled")
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    /** Trong thời gian đếm ngược giải thích, consume() trả về ngay: hạn mức bảng điều khiển hiển thị cũng phải bằng 0 (cùng một loại "hai tiêu chuẩn") */
    private fun feedbackNoContradiction(context: Context) {
        val name = "vendor-fix-feedback.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0)
                .put("dailyLimitEnabled", true).put("allDay", true).put("scheduleMode", "allow")
                .put("roundsLimitEnabled", false).put("restEnabled", false))
            engine.remote("credit", 20, "regression")
            check(engine.status().getString("reason").isEmpty())
            val now = SystemClock.elapsedRealtime()
            val boot = android.provider.Settings.Global.getInt(context.contentResolver, "boot_count", -1)
            store.set("feedback_deadline", JSONObject().put("boot", boot).put("atElapsed", now)
                .put("untilElapsed", now + 60000).put("until", System.currentTimeMillis() + 60000).toString())
            val held = engine.status()
            check(held.getString("reason") == "feedback") { "Điều kiện tiên quyết: trong lúc đếm ngược giải thích thì reason phải là feedback, thực tế ${held.getString("reason")}" }
            check(held.getLong("remainingSeconds") == 0L && held.getLong("freeQuotaSeconds") == 0L) {
                "Trong lúc đếm ngược giải thích consume() không trừ giờ, bảng điều khiển không được hiển thị hạn mức có thể trừ nữa: $held"
            }
            val before = store.get("used_ms").toLongOrNull() ?: 0L
            engine.consume(5000)
            check((store.get("used_ms").toLongOrNull() ?: 0L) == before) { "Trong lúc đếm ngược giải thích không được trừ giờ" }
            checkNoContradiction(engine, store, "Đếm ngược giải thích")
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ------------------------------------------------------------------ #93 Nhận diện tiền cảnh

    private fun foregroundNeverSelf(context: Context) {
        val self = context.packageName
        val identifiable = WatchAccessibilityService.connected || Foreground.hasUsageAccess(context)
        Foreground.clearExternal()
        check(Foreground.current(context) != self) { "#93: Khi không nhận diện được gì không được trả về tên gói của chính mình (phải trả về null)" }

        // Sự kiện Activity / cửa sổ nổi của chính mình (#96) không được coi là "ứng dụng bé đang dùng"
        Foreground.update(self, "com.studyontv.tv.MainActivity")
        check(Foreground.lastPackage == self) { "Điều kiện tiên quyết: sự kiện tên gói của chính mình phải đã vào cache" }
        check(Foreground.current(context) != self) { "#93: Tên gói của chính mình phải là null hoặc bị lọc, không được coi là ứng dụng tiền cảnh" }
        check(Foreground.lastReal() != self) { "#93: Tên gói của chính mình không được vào \"ứng dụng tiền cảnh thực gần nhất\"" }

        // Ứng dụng bên ngoài vẫn phải được nhận diện bình thường (khi không có tín hiệu nhận diện nào khác thì lấy theo sự kiện gần nhất)
        Foreground.update("com.example.player", "com.example.player.PlayerActivity")
        val external = Foreground.current(context)
        check(external != self) { "#93: Ở kịch bản ứng dụng bên ngoài lại trả về tên gói của chính mình" }
        if (!identifiable) check(external == "com.example.player") { "Ứng dụng bên ngoài phải nhận diện được, thực tế $external" }

        // Cache quá cũ rõ ràng không được tin dùng trực tiếp (sự kiện trợ năng đã dừng từ lâu)
        Foreground.backdateCaches(Foreground.STALE_MS + 60_000)
        val stale = Foreground.current(context)
        check(stale != self) { "#93: Ở kịch bản cache cũ lại trả về tên gói của chính mình" }
        check(stale != "com.example.player") { "#93: Cache hơn 30 phút chưa cập nhật không được coi là tiền cảnh hiện tại" }

        Foreground.clearExternal()
        check(Foreground.lastPackage == null && Foreground.lastReal() == null) { "Sau clearExternal phải xóa sạch cache" }
        check(Foreground.current(context) != self) { "Sau clearExternal vẫn không được trả về tên gói của chính mình" }
    }

    /** Bảng phụ huynh / xuất chẩn đoán đọc chính những trường này: #17 cần biết "hiện không nhận diện được ứng dụng tiền cảnh", #92 cần biết nguyên nhân thăm dò thất bại */
    private fun diagnostics(context: Context) {
        val diag = GateService.diagnostics(context)
        for (key in listOf("foregroundPackage", "foregroundIdentified", "ownActivityForeground", "monitoringCapability",
            "overlayProbeOk", "overlayProbeError", "overlayProbeErrorKind", "overlayProbeAgeSeconds")) {
            check(diag.has(key)) { "#17/#92: Chẩn đoán thiếu trường $key ($diag)" }
        }
        if (!OverlayAccess.settingsCanDraw(context)) {
            check(diag.getString("overlayProbeError").isNotEmpty()) { "#92: Nguyên nhân thất bại thăm dò cửa sổ nổi phải vào chẩn đoán ($diag)" }
            check(diag.getString("overlayProbeErrorKind").isNotEmpty()) { "#92: Thất bại thăm dò cửa sổ nổi phải được phân loại ($diag)" }
            check(diag.getString("overlay").isNotEmpty())
        }
    }

    // ------------------------------------------------------------------ #92 Thăm dò cửa sổ nổi

    private fun overlayProbe(context: Context) {
        val settings = OverlayAccess.settingsCanDraw(context)
        val accessible = GateOverlay.canDraw(context)
        if (settings) {
            // Thiết bị này vốn đã cấp quyền: chỉ đảm bảo không ném ngoại lệ, kết luận nhất quán (thăm dò không chạy khi Settings là true)
            check(accessible) { "Khi Settings cho phép thì canDraw() phải là true" }
            return
        }
        check(OverlayAccess.lastProbeAt > 0) {
            "#92: Khi Settings.canDrawOverlays=false phải từng thử thật một lần thăm dò addView"
        }
        check(!accessible) { "#92: Khi hệ thống thực sự không cho phép thì canDraw() vẫn phải là false" }
        check(OverlayAccess.lastProbeError.isNotEmpty()) { "#92: Khi thăm dò thất bại phải ghi lại nguyên nhân đọc được (tên lớp ngoại lệ + loại cửa sổ)" }
        check(OverlayAccess.lastProbeError.contains("TYPE_")) {
            "#92: Nguyên nhân thăm dò thất bại phải ghi rõ loại cửa sổ, thực tế: ${OverlayAccess.lastProbeError}"
        }
        check(OverlayAccess.lastProbeError.contains("Exception") || OverlayAccess.lastProbeError.contains("Security")) {
            "#92: Nguyên nhân thăm dò thất bại phải ghi rõ tên lớp ngoại lệ, thực tế: ${OverlayAccess.lastProbeError}"
        }
        check(OverlayAccess.lastProbeErrorKind.isNotEmpty()) { "#92: Thăm dò thất bại phải phân loại (permission / bad-token / ...)" }
        // Không được biến thăm dò thành chạy mỗi giây một lần
        check(SystemClock.elapsedRealtime() - OverlayAccess.lastProbeAt < OverlayAccess.RETRY_MS) {
            "Vừa thăm dò xong phải dùng lại kết quả (không cho phép mỗi lần canDraw đều addView)"
        }

        // Thăm dò thất bại phải gỡ bỏ cửa sổ sạch sẽ: thử lại lần nữa kết luận phải nhất quán, và không được báo "đã được thêm rồi"
        OverlayAccess.invalidate()
        val again = GateOverlay.canDraw(context)
        check(again == accessible) { "Kết luận của các lần thăm dò lặp lại phải nhất quán (cửa sổ còn sót sẽ làm lần thăm dò thứ hai thất bại)" }
        check(!OverlayAccess.lastProbeError.contains("already been added", true)) {
            "Cửa sổ thăm dò phải được gỡ sạch, không được để sót: ${OverlayAccess.lastProbeError}"
        }
    }
}

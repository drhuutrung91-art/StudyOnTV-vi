package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiểm thử hồi quy cho hai bug thực tế (chỉ dùng cơ sở dữ liệu độc lập, không chạm bộ đề gia đình):
 *  Bug 1 Sau khi phụ huynh xóa câu hỏi, trang làm bài của bé vẫn hiển thị câu đã xóa
 *  Bug 2 Sau khi nâng cấp "thời gian còn lại không đổi, coi như vô dụng; mở phần mềm chỉ trả lời được một lần"
 */
object BugFixRegression {
    private fun answer(round: JSONObject, selection: Int) = JSONObject().put("roundId", round.getString("id"))
        .put("nonce", round.getString("nonce")).put("selections", JSONArray().put(selection))

    private fun seed(store: LocalStore, id: String, bank: String = "Bộ đề mặc định", type: String = "single", level: String = "") {
        val item = JSONObject().put("id", id).put("q", "Câu hỏi $id").put("difficulty", 2).put("bank", bank).put("level", level)
        if (type == "subjective") item.put("type", "subjective").put("modelAnswer", "Đáp án tham khảo")
        else item.put("type", type).put("a", JSONArray(listOf("A", "B", "C", "D"))).put("k", 0)
        store.upsertQuestion(item)
    }

    /** Cấu hình cơ bản: không giới hạn số lượt, khả dụng cả ngày, không đếm ngược giải thích, tập trung vào hành vi hạn mức thời gian */
    private fun base(engine: LearningEngine, vararg extra: Pair<String, Any>): JSONObject {
        val config = JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("sessionMinutes", 10)
            .put("questionsPerRound", 3).put("extraEnabled", false).put("allDay", true).put("roundsPerDay", 100)
            .put("roundsLimitEnabled", false).put("passRatio", 0.6).put("wrongReviewSeconds", 0)
            .put("restEnabled", false).put("dailyLimitEnabled", true).put("playMode", "round")
            .put("scheduleMode", "allow").put("childSelectLevel", false)
        extra.forEach { (key, value) -> config.put(key, value) }
        return engine.saveConfig(config)
    }

    private fun startRound(engine: LearningEngine): JSONObject {
        val started = engine.start()
        check(!started.has("blocked")) { "start bị chặn: ${started.optString("blocked")}" }
        check(!started.has("watching")) { "start trả về watching, nghĩa là vẫn còn số dư chưa dùng hết" }
        check(!started.has("free")) { "start trả về free, môi trường kiểm thử phải là khả dụng cả ngày" }
        return started
    }

    private fun playRound(engine: LearningEngine, correct: Int = 0): JSONObject {
        var round = startRound(engine)
        var result = engine.answer(answer(round, correct))
        var guard = 0
        while (!result.getBoolean("finished") && guard++ < 40) {
            round = result.getJSONObject("next")
            result = engine.answer(answer(round, correct))
        }
        check(result.getBoolean("finished")) { "Một lượt làm bài không thể kết thúc" }
        return result
    }

    /** Trừ liên tục theo từng bước 1 giây, trả về số mili-giây thực tế đã trừ (dùng để đối chiếu hiển thị bảng điều khiển) */
    private fun drain(engine: LearningEngine, store: LocalStore, seconds: Int = 3600): Long {
        var drained = 0L
        repeat(seconds) {
            val before = store.get("used_ms").toLongOrNull() ?: 0L
            engine.consume(1000)
            val after = store.get("used_ms").toLongOrNull() ?: 0L
            if (after == before) return drained
            drained += after - before
        }
        return drained
    }

    /**
     * Hạn mức có thể trừ mà bảng điều khiển hiển thị phải bằng hạn mức thực tế consume() trừ được (cho phép sai số 1 giây).
     * Trước đây status() trả thẳng credit_ms; sau khi phụ huynh thu hồi thời lượng / hạn mức miễn phí chiếm hết giới hạn thì bảng điều khiển sẽ hiển thị
     * còn số dư nhưng không trừ nổi 1 giây (phản hồi người dùng: thời gian còn lại không đổi).
     */
    private fun checkSelfConsistent(engine: LearningEngine, store: LocalStore, label: String) {
        val status = engine.status()
        val reported = (status.getLong("remainingSeconds") + status.getLong("freeQuotaSeconds")) * 1000
        val drained = drain(engine, store)
        check(drained <= reported + 1000) { "$label: Thực tế đã trừ ${drained}ms nhiều hơn ${reported}ms bảng điều khiển hiển thị" }
        check(reported - drained <= 1000) { "$label: Bảng điều khiển hiển thị ${reported}ms nhưng chỉ trừ được $drained ms (có số dư nhưng không trừ được)" }
    }

    /** Bất biến hạn mức hằng ngày: đã dùng + số dư thưởng + hạn mức miễn phí <= giới hạn hằng ngày, phá vỡ nó chính là "thưởng dùng mãi không hết" */
    private fun checkBudgetInvariant(engine: LearningEngine, store: LocalStore, label: String) {
        val status = engine.status()
        val used = store.get("used_ms").toLongOrNull() ?: 0L
        val credit = store.get("credit_ms").toLongOrNull() ?: 0L
        val free = (store.get("free_quota_ms").toLongOrNull() ?: 0L) + (store.get("boot_quota_ms").toLongOrNull() ?: 0L)
        val limit = status.optLong("todayLimitMinutes") * 60000
        if (status.isNull("todayLimitMinutes")) return
        if (used >= limit) return   // Sau khi phụ huynh thu hồi thời lượng thì trong ngày vốn dĩ phải hết
        check(used + credit + free <= limit) { "$label: Đã dùng ${used}ms + số dư ${credit}ms + miễn phí ${free}ms vượt quá giới hạn ngày ${limit}ms" }
    }

    private fun acrossDay(engine: LearningEngine) {
        engine.status()
    }

    fun run(context: Context) {
        deletionRepair(context)
        migration(context)
        timeBudget(context)
        roundResume(context)
        reviewRecovery(context)
        watchAndWhitelist(context)
        questionOrder(context)
    }

    // ------------------------------------------- #230 Thứ tự ra đề: câu chưa làm ra trước
    private fun questionOrder(context: Context) {
        val name = "bugfix-order.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            check(!store.config().optBoolean("newFirst", true)) { "\"Câu chưa làm ra trước\" mặc định phải tắt" }
            seed(store, "o1"); seed(store, "o2"); seed(store, "o3")
            store.presented("o1"); store.presented("o2")
            // Trong sắp xếp có RANDOM(), lấy nhiều lần để xác nhận câu chưa từng ra luôn đứng đầu
            repeat(5) {
                val first = store.questions(limit = 10, newFirst = true).getJSONObject(0).getString("id")
                check(first == "o3") { "Ưu tiên câu mới phải ra câu chưa làm trước, thực tế ra trước $first" }
            }
            // Khi tắt không đảm bảo thứ tự, nhưng phải ra đề bình thường
            check(store.questions(limit = 10).length() == 3)
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ------------------------------------------- #148 Tính bù thời gian / Danh sách trắng không tính giờ
    private fun watchAndWhitelist(context: Context) {
        // Trong lúc tiến trình bị giết: chỉ bù khoảng trống "thiết bị đang thức"; khởi động lại hoặc quá ngắn không bù; vượt trần bù theo mức trần chứ không về 0
        check(WatchGap.recoverMs(100_000, 100_000, 130_000, 130_000) == 30_000L)
        check(WatchGap.recoverMs(100_000, 100_000, 130_000, 200_000) == 30_000L) { "Thời gian ngủ sâu không được tính là thời gian xem" }
        check(WatchGap.recoverMs(100_000, 100_000, 30_000, 100_000) == 0L) { "Sau khi thiết bị khởi động lại không được tính bù" }
        check(WatchGap.recoverMs(100_000, 100_000, 101_000, 101_000) == 0L) { "Khoảng trống quá nhỏ không bù" }
        check(WatchGap.recoverMs(100_000, 100_000, 102_000, 102_000) == 2_000L) { "Khoảng trống 2 giây phải tính bù" }
        check(WatchGap.recoverMs(100_000, 100_000, 100_000 + 22 * 60_000, 100_000 + 22 * 60_000) == 22 * 60_000L) { "Khoảng trống 22 phút phải tính bù đầy đủ" }
        check(WatchGap.recoverMs(100_000, 100_000, 100_000 + 90 * 60_000, 100_000 + 90 * 60_000) == WatchGap.MAX_RECOVER_MS) { "Vượt trần phải tính bù theo mức trần" }
        check(WatchGap.recoverMs(0, 0, 100_000, 100_000) == 0L)

        check(WatchWhitelist.normalize(listOf(" com.example.app ", "com.example.app", "")) == listOf("com.example.app"))
        try { WatchWhitelist.normalize(listOf("not a package")); error("Tên gói không hợp lệ phải bị từ chối") } catch (_: IllegalArgumentException) { }
        try { WatchWhitelist.normalize((0..100).map { "com.example.app$it" }); error("Quá 100 mục phải bị từ chối") } catch (_: IllegalArgumentException) { }

        val name = "bugfix-watch.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            base(engine)
            store.saveConfig(JSONObject().put("watchWhitelist", JSONArray(listOf("com.example.app", "com.example.app"))))
            check(store.config().getJSONArray("watchWhitelist").length() == 1) { "Danh sách trắng phải lọc trùng" }
            check(WatchWhitelist.of(store.config()).contains("com.example.app"))
            try {
                store.saveConfig(JSONObject().put("watchWhitelist", JSONArray(listOf("bad"))))
                error("Tên gói không hợp lệ phải bị từ chối")
            } catch (_: IllegalArgumentException) { }
            check(store.config().optBoolean("allowQuizUnlock") == false) { "Mở khóa bằng mật khẩu ở trang làm bài mặc định tắt" }
            store.saveConfig(JSONObject().put("allowQuizUnlock", true))
            check(store.config().getBoolean("allowQuizUnlock")) { "Công tắc mở khóa bằng mật khẩu ở trang làm bài phải lưu được" }

            // Tính bù phải trừ thời lượng thật giống tick bình thường (mỗi lần consume tối đa 5 giây, chia nhỏ xong phải trừ đủ 30 giây)
            // Trước tiên nhờ phụ huynh cộng thêm một ít số dư: khi số dư bằng 0 thì consume vốn không có gì để trừ
            engine.remote("credit", 10, "test")
            val before = engine.status().getLong("remainingSeconds")
            engine.consumeRecovered(30_000)
            val after = engine.status().getLong("remainingSeconds")
            check(before - after in 25..30) { "Tính bù 30 giây phải trừ 25–30 giây, thực tế ${before - after}" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ---------------------------------------------------------------- Bug 1
    private fun deletionRepair(context: Context) {
        val name = "bugfix-delete.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            base(engine, "questionsPerRound" to 3)

            // Xóa từng câu: câu bị xóa đúng là câu đang trên tay bé -> phải đổi ngay sang câu còn tồn tại và tăng quizGeneration
            seed(store, "a")
            seed(store, "b")
            var round = startRound(engine)
            val current = round.getJSONObject("question").getString("id")
            val other = if (current == "a") "b" else "a"
            val generation = engine.status().getLong("quizGeneration")
            check(engine.deleteQuestions(listOf(current)) == 1)
            check(engine.status().getLong("quizGeneration") == generation + 1) { "Xóa một câu phải làm frontend tự tải lại" }
            val stored = JSONObject(store.get("active_round"))
            check(stored.getJSONObject("question").getString("id") == other) { "Câu bị xóa phải đổi ngay sang câu còn tồn tại" }
            check(stored.getString("nonce") != round.getString("nonce")) { "Đổi câu phải đổi nonce, đáp án cũ không còn hiệu lực" }
            val next = engine.answer(answer(stored, 0))
            check(!next.has("error") && !next.has("blocked")) { "Câu vừa đổi ra phải trả lời bình thường được: $next" }

            // Xóa đến khi không còn câu nào: hủy lượt hiện tại, start() trả về thông báo rõ ràng "Bộ đề trống"
            store.set("credit_ms", "0")
            store.set("used_ms", "0")
            val now = engine.status().getLong("quizGeneration")
            check(engine.deleteQuestions(listOf(other)) == 1)
            check(store.get("active_round").isEmpty()) { "Sau khi xóa cạn câu hỏi không được dùng tiếp câu cũ" }
            check(engine.status().getLong("quizGeneration") == now + 1)
            val empty = try { engine.start(); error("Khi bộ đề trống phải báo lỗi") } catch (e: IllegalArgumentException) { e.message ?: "" }
            check(empty.contains("Bộ đề trống")) { "Frontend phải hiển thị được thông báo bộ đề trống rõ ràng, thực tế là: $empty" }

            // Xóa theo bộ đề: chỉ xóa bộ đề bé đang dùng, câu ở bộ đề bên cạnh phải thế vào
            store.deleteQuestions(store.idsInBank("Bộ đề mặc định"))
            seed(store, "m1", bank = "Toán")
            seed(store, "m2", bank = "Toán")
            round = startRound(engine)
            check(round.getJSONObject("question").optString("bank") == "Toán")
            seed(store, "y1", bank = "Tiếng Việt")
            seed(store, "y2", bank = "Tiếng Việt")
            val beforeBank = engine.status().getLong("quizGeneration")
            check(engine.clearQuestions("Toán") == 2)
            val afterBank = JSONObject(store.get("active_round"))
            check(afterBank.getJSONObject("question").optString("bank") == "Tiếng Việt") { "Sau khi xóa bộ đề phải đổi sang câu của bộ đề khác" }
            check(engine.status().getLong("quizGeneration") == beforeBank + 1)

            // Xóa bộ đề khác không được làm phiền bé: câu hỏi và nonce đều không được đổi
            val untouchedGeneration = engine.status().getLong("quizGeneration")
            val untouchedNonce = afterBank.getString("nonce")
            store.set("credit_ms", "0"); store.set("used_ms", "0")
            check(engine.clearQuestions("Toán") == 0)
            check(engine.status().getLong("quizGeneration") == untouchedGeneration) { "Câu không bị xóa thì không được làm mới trang" }
            check(JSONObject(store.get("active_round")).getString("nonce") == untouchedNonce)

            // Xóa hàng loạt: xóa luôn câu trên tay bé cùng một lần (vẫn còn một câu khác để thế vào)
            seed(store, "y3", bank = "Tiếng Việt")
            store.set("credit_ms", "0"); store.set("used_ms", "0")
            val batchRound = JSONObject(store.get("active_round"))
            val batchId = batchRound.getJSONObject("question").getString("id")
            val batchGeneration = engine.status().getLong("quizGeneration")
            check(engine.deleteQuestions(listOf(batchId, "y3")) == 2)
            check(engine.status().getLong("quizGeneration") == batchGeneration + 1)
            check(store.questionExists(JSONObject(store.get("active_round")).getJSONObject("question").getString("id")))

            // Xóa toàn bộ bộ đề: hủy lượt hiện tại + frontend tải lại
            val clearGeneration = engine.status().getLong("quizGeneration")
            check(engine.clearQuestions() > 0)
            check(store.get("active_round").isEmpty() && store.get("feedback_deadline").isEmpty())
            check(engine.status().getLong("quizGeneration") == clearGeneration + 1)

            // Bé vừa gửi bài của câu đã bị xóa (xóa trực tiếp từ bên ngoài bỏ qua deleteQuestions): khôi phục được, không sập không treo
            seed(store, "k1")
            seed(store, "k2")
            store.set("credit_ms", "0"); store.set("used_ms", "0")
            val raceRound = startRound(engine)
            val raceId = raceRound.getJSONObject("question").getString("id")
            val raceGeneration = engine.status().getLong("quizGeneration")
            store.deleteQuestions(listOf(raceId))
            val recovered = engine.answer(answer(raceRound, 0))
            check(recovered.getBoolean("recovered")) { "Trả lời câu đã bị xóa phải trả về kết quả khôi phục được: $recovered" }
            check(engine.status().getLong("quizGeneration") == raceGeneration + 1)
            check(recovered.getJSONObject("status").optLong("quizGeneration") == raceGeneration + 1)
            check(store.questionExists(JSONObject(store.get("active_round")).getJSONObject("question").getString("id")))
            val logged = (0 until store.recentEvents(50).length()).map { store.recentEvents(50).getJSONObject(it) }
                .any { it.getString("type") == "answer_question_deleted" }
            check(logged) { "Trả lời câu đã bị xóa phải ghi lại một dòng nhật ký chẩn đoán" }

            // Khi câu hỏi bị xóa sạch cũng vậy: trả về kết quả khôi phục được, và start() đưa ra thông báo bộ đề trống
            val lastRound = JSONObject(store.get("active_round"))
            store.deleteQuestions(listOf(lastRound.getJSONObject("question").getString("id")))
            val nothingLeft = engine.answer(answer(lastRound, 0))
            check(nothingLeft.getBoolean("recovered") && store.get("active_round").isEmpty())
            val message = try { engine.start(); error("Khi bộ đề trống phải báo lỗi") } catch (e: IllegalArgumentException) { e.message ?: "" }
            check(message.contains("Bộ đề trống"))

            // Câu tự luận bị xóa khi đang chờ chấm: bản ghi chấm phải đánh dấu skipped, không để bé chờ mãi
            store.deleteQuestions(store.idsInBank("Tiếng Việt"))
            seed(store, "sub", type = "subjective")
            store.set("credit_ms", "0"); store.set("used_ms", "0")
            engine.saveConfig(JSONObject().put("questionsPerRound", 2))
            val subjective = startRound(engine)
            check(subjective.getJSONObject("question").getString("type") == "subjective")
            val pending = engine.answer(JSONObject().put("roundId", subjective.getString("id"))
                .put("nonce", subjective.getString("nonce")).put("text", "Đáp án của tôi").put("drawing", ""))
            check(pending.getBoolean("pending"))
            val reviewId = pending.getString("reviewId")
            seed(store, "sub-next")
            check(engine.deleteQuestions(listOf("sub")) == 1)
            check(store.review(reviewId)?.getString("state") == "skipped") { "Xóa câu đang chờ chấm phải đánh dấu bản ghi chấm là skipped" }
            val afterReview = JSONObject(store.get("active_round"))
            check(!afterReview.has("pendingReview")) { "Bé không được kẹt mãi ở trang chờ chấm bài" }
            check(store.questionExists(afterReview.getJSONObject("question").getString("id")))
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ------------------------------------------------- Bug 2.1 Di chuyển nâng cấp
    private fun migration(context: Context) {
        val name = "bugfix-migrate.db"
        context.deleteDatabase(name)
        try {
            val day = LocalStore(context, name).use { it.startOfToday() }
            val activeRound = JSONObject().put("id", "r1").put("mode", "round").put("answered", 2).put("target", 5)
                .put("question", JSONObject().put("id", "keep"))
            LocalStore(context, name).use { old ->
                seed(old, "keep")
                old.saveConfig(JSONObject().put("dailyMinutes", 55))
                val values = mapOf("active_round" to activeRound.toString(), "credit_ms" to "900000", "used_ms" to "600000",
                    "free_quota_ms" to "180000", "cap_adjust_ms" to "300000", "usage_day" to day.toString(),
                    "wrong_progress" to "2", "extra_pool" to "4")
                values.forEach { (key, value) -> old.set(key, value) }
                old.writableDatabase.execSQL("DROP TABLE question_stats")
                old.writableDatabase.version = 5
            }
            // Khởi động lặp lại (dịch vụ bị giết / tự khởi động khi bật máy) đều không được cuốn trôi dữ liệu cũ
            repeat(3) { attempt ->
                LocalStore(context, name).use { migrated ->
                    check(migrated.readableDatabase.version == 10) { "Lần mở thứ ${attempt + 1} phải nâng cấp lên v10" }
                    check(migrated.get("active_round") == activeRound.toString()) { "Sau nâng cấp phải giữ lại lượt đang diễn ra" }
                    check(migrated.get("credit_ms") == "900000") { "Sau nâng cấp phải giữ lại thời gian còn lại" }
                    check(migrated.get("used_ms") == "600000") { "Sau nâng cấp phải giữ lại thời lượng đã dùng" }
                    check(migrated.get("free_quota_ms") == "180000") { "Sau nâng cấp phải giữ lại hạn mức miễn phí" }
                    check(migrated.get("cap_adjust_ms") == "300000") { "Sau nâng cấp phải giữ lại hạn mức phụ huynh cộng/trừ" }
                    check(migrated.get("usage_day") == day.toString()) { "Sau nâng cấp không được đặt lại lượng dùng trong ngày" }
                    check(migrated.config().getInt("dailyMinutes") == 55)
                    val engine = LearningEngine(migrated)
                    val status = engine.status()
                    check(status.getLong("remainingSeconds") == 900L) { "Sau nâng cấp thời gian còn lại không được về 0, thực tế ${status.getLong("remainingSeconds")}" }
                    check(status.getDouble("usedMinutes") == 10.0)
                    check(status.getDouble("todayLimitMinutes") == 60.0) { "55 phút + 5 phút phụ huynh cộng = 60, thực tế ${status.getDouble("todayLimitMinutes")}" }
                    check(migrated.questions().length() == 1 && migrated.questions().getJSONObject(0).getJSONObject("stats").getInt("presented") == 0)
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    // ------------------------------- Bug 2.2/2.3/2.4 Hạn mức tính giờ và tính nhất quán trạng thái
    private fun timeBudget(context: Context) {
        val name = "bugfix-time.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            seed(store, "t1")
            seed(store, "t2")

            // Kịch bản 1: Thời lượng miễn phí và số dư thưởng cùng tồn tại -- khi phát thưởng không được lấn chỗ hạn mức miễn phí, nếu không thưởng sẽ mãi không trừ được
            base(engine, "dailyMinutes" to 5, "dailyFreeMinutes" to 3, "sessionMinutes" to 5, "questionsPerRound" to 1)
            store.set("usage_day", "0")
            acrossDay(engine)
            check(store.get("free_quota_ms") == "180000") { "Sang ngày mới phải ghi 3 phút hạn mức miễn phí" }
            val rewarded = playRound(engine)
            checkBudgetInvariant(engine, store, "Thời lượng miễn phí + thưởng cùng tồn tại")
            check(rewarded.getDouble("rewardMinutes") <= 2.0) { "Hạn mức miễn phí đã chiếm giới hạn, thưởng tối đa 2 phút, thực tế ${rewarded.getDouble("rewardMinutes")}" }
            checkSelfConsistent(engine, store, "Thời lượng miễn phí + thưởng cùng tồn tại")
            check(engine.status().getString("reason") == "quota") { "Sau khi dùng hết hạn mức phải ghi rõ là quota, thay vì hiển thị vẫn còn số dư" }
            check(store.get("credit_ms") == "0") { "Số dư thưởng có thể trừ được không được còn sót lại" }

            // Kịch bản 2: Đã dùng hết giới hạn trong ngày -- bảng điều khiển hiển thị 0, consume cũng không trừ nữa
            store.set("used_ms", (5 * 60000L).toString()); store.set("credit_ms", "600000"); store.set("free_quota_ms", "0")
            val full = engine.status()
            check(full.getString("reason") == "quota")
            check(full.getLong("remainingSeconds") == 0L && full.getLong("freeQuotaSeconds") == 0L) { "Sau khi dùng hết hạn mức không được vẫn hiển thị thời gian còn lại" }
            checkSelfConsistent(engine, store, "Đã dùng hết giới hạn trong ngày")

            // Kịch bản 3: Phụ huynh thu hồi thời lượng trước hạn -- phần bị thu hồi không được xuất hiện dưới dạng "thời gian còn lại" nữa
            store.set("usage_day", "0")
            acrossDay(engine)
            store.set("credit_ms", "600000"); store.set("used_ms", "120000")
            val removed = engine.remote("credit", -8, "test")
            checkBudgetInvariant(engine, store, "Phụ huynh thu hồi thời lượng")
            checkSelfConsistent(engine, store, "Phụ huynh thu hồi thời lượng")
            check(removed.getLong("remainingSeconds") >= 0L)
            check(engine.status().getString("reason") == "timeup" || engine.status().getString("reason") == "quota") {
                "Sau khi thu hồi thời lượng phải đưa ra lý do rõ ràng, thực tế ${engine.status().getString("reason")}"
            }

            // Kịch bản 4: Tắt giới hạn hằng ngày -- số dư vẫn trừ bình thường, todayLimitMinutes là null
            store.set("usage_day", "0")
            acrossDay(engine)
            engine.saveConfig(JSONObject().put("dailyLimitEnabled", false))
            store.set("credit_ms", "600000"); store.set("used_ms", (5 * 60000L).toString())
            val unlimited = engine.status()
            check(unlimited.isNull("todayLimitMinutes"))
            check(unlimited.getLong("remainingSeconds") == 600L) { "Sau khi tắt giới hạn hằng ngày, số dư không được bị giới hạn chặn" }
            checkSelfConsistent(engine, store, "Tắt giới hạn hằng ngày")
            check(store.get("credit_ms") == "0") { "Khi tắt giới hạn hằng ngày phải thực sự trừ hết số dư" }
            engine.saveConfig(JSONObject().put("dailyLimitEnabled", true))
            checkSelfConsistent(engine, store, "Bật lại giới hạn hằng ngày")

            // Kịch bản 5: Đặt lại khi sang ngày mới -- hạn mức, cap_adjust, thời lượng miễn phí khôi phục theo thiết kế
            engine.saveConfig(JSONObject().put("dailyLimitEnabled", true).put("dailyMinutes", 40).put("dailyFreeMinutes", 5))
            store.set("usage_day", "0")
            acrossDay(engine)
            store.set("credit_ms", "600000"); store.set("used_ms", "1200000"); store.set("cap_adjust_ms", "-600000")
            store.set("boot_quota_ms", "60000")
            store.set("usage_day", "0")
            val nextDay = engine.status()
            check(store.get("credit_ms") == "0" && store.get("used_ms") == "0") { "Sang ngày mới phải đặt lại thời lượng đã dùng và số dư trong ngày" }
            check(store.get("cap_adjust_ms") == "0") { "Sang ngày mới phải xóa phần bù giới hạn do phụ huynh cộng/trừ để lại" }
            // freeQuotaSeconds là hạn mức miễn phí "thực tế khả dụng hôm nay": miễn phí hằng ngày 300 giây + miễn phí khi bật máy 60 giây chưa dùng hết trong cùng chu kỳ thức dậy.
            // Cả bảng điều khiển và huy hiệu đều dùng trực tiếp tổng này, nên phải bao gồm miễn phí khi bật máy và tổng cả hai không được vượt hạn mức còn lại trong ngày.
            check(nextDay.getLong("freeQuotaSeconds") == 360L) { "Sang ngày mới phải khôi phục hạn mức miễn phí hằng ngày và tiếp tục giữ phần miễn phí bật máy chưa dùng hết trong chu kỳ thức dậy này" }
            check(nextDay.getLong("bootFreeSeconds") == 60L) { "Số dư miễn phí khi bật máy cần đọc được riêng" }
            check(store.get("free_quota_ms") == "300000") { "Bản thân hạn mức miễn phí hằng ngày chỉ được là 5 phút đã cấu hình" }
            check(nextDay.getDouble("todayLimitMinutes") == 40.0)
            check(nextDay.getDouble("usedMinutes") == 0.0 && nextDay.getLong("remainingSeconds") == 0L)
            check(nextDay.getString("reason") == "") { "Sang ngày mới có hạn mức miễn phí phải dùng được, thực tế ${nextDay.getString("reason")}" }
            // Gọi lại lần nữa không được xóa mất lượng dùng vừa phát sinh (day() phải lũy đẳng)
            engine.consume(1000)
            val used = store.get("used_ms")
            engine.status()
            check(store.get("used_ms") == used) { "day() không được mỗi lần làm mới lại xóa lượng dùng trong ngày về 0" }

            // Kịch bản 6: Giới hạn số lượt -- đạt số lượt nhưng vẫn còn số dư thì vẫn xem TV được, dùng hết mới khóa
            // Các kịch bản trước đã hoàn thành một số lượt, nên đặt giới hạn theo "số lượt đã xong hiện tại + 1" để đảm bảo lượt này đúng là lượt cuối.
            val beforeRounds = engine.status().getLong("roundsDoneToday")
            engine.saveConfig(JSONObject().put("roundsLimitEnabled", true).put("roundsPerDay", (beforeRounds + 1).toInt())
                .put("questionsPerRound", 1).put("dailyMinutes", 20).put("dailyFreeMinutes", 1).put("sessionMinutes", 2))
            store.set("usage_day", "0")
            acrossDay(engine)
            playRound(engine)
            engine.flushUsage()
            check(engine.status().getLong("roundsDoneToday") == beforeRounds + 1) { "Lượt này phải được tính là đã hoàn thành" }
            check(engine.status().getString("reason") == "") { "Đạt số lượt nhưng vẫn còn số dư không được khóa ngay" }
            checkSelfConsistent(engine, store, "Ranh giới giới hạn số lượt")
            // Bản thân checkSelfConsistent sẽ dùng bước 1 giây để trừ hết hạn mức có thể trừ; trừ xong mới kiểm chứng "đạt số lượt là khóa"
            check(engine.status().getString("reason") == "rounds") { "Sau khi dùng hết thưởng phải khóa do giới hạn số lượt, thực tế ${engine.status().getString("reason")}" }
            check(engine.start().optString("blocked") == "rounds")
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ------------------------- Bug 2.2 Lượt đang diễn ra: ảnh chụp cũ / khởi động lại dịch vụ / bộ đề trống
    private fun roundResume(context: Context) {
        val name = "bugfix-round.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            seed(store, "r1"); seed(store, "r2"); seed(store, "r3")
            base(engine, "questionsPerRound" to 3, "extraEnabled" to true)

            // Sau khi đã trả lời một câu mà phụ huynh đổi quy tắc: tiếp tục dùng ảnh chụp cũ, không được kẹt ở câu thứ hai
            var round = startRound(engine)
            var result = engine.answer(answer(round, 0))
            check(JSONObject(store.get("active_round")).getInt("answered") == 1)
            engine.saveConfig(JSONObject().put("questionsPerRound", 5).put("dailyMinutes", 60).put("extraEnabled", true))
            val restarted = LearningEngine(store)   // Khởi tạo lại sau khi dịch vụ bị hệ thống giết
            round = JSONObject(store.get("active_round"))
            result = restarted.answer(answer(round, 0))
            round = if (result.getBoolean("finished")) round else JSONObject(store.get("active_round"))
            result = if (result.getBoolean("finished")) result else restarted.answer(answer(round, 0))
            check(result.getBoolean("finished")) { "Một lượt dùng ảnh chụp quy tắc cũ phải làm xong được" }
            check(result.getBoolean("passed") && result.getDouble("rewardMinutes") > 0)
            check(store.get("credit_ms").toLong() > 0) { "quiz_pass phải thực sự cộng thêm thời gian thưởng" }
            val pass = (0 until store.recentEvents(20).length()).map { store.recentEvents(20).getJSONObject(it) }
                .filter { it.getString("type") == "quiz_pass" }
            check(pass.isNotEmpty() && pass.first().getJSONObject("payload").getDouble("minutes") > 0) { "Số phút ghi trong quiz_pass không được là 0" }

            // Khi bộ đề bị xóa sạch không được dừng lại ở câu cũ: answer() trả về quizEmpty, hủy lượt hiện tại
            store.set("credit_ms", "0"); store.set("used_ms", "0")
            val last = startRound(engine)
            store.deleteQuestions(listOf("r1", "r2", "r3"))
            val empty = engine.answer(answer(last, 0))
            check(empty.getBoolean("quizEmpty")) { "Khi không có câu tiếp theo phải báo cho frontend là bộ đề trống: $empty" }
            check(empty.optString("quizEmptyMessage").contains("Bộ đề trống")) { "Thông báo nhắc phải hiển thị trực tiếp được trên frontend" }
            check(store.get("active_round").isEmpty())
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    // ------------------------------------- Bug 2.2 Sót trạng thái chờ chấm / sót đếm ngược giải thích
    private fun reviewRecovery(context: Context) {
        val name = "bugfix-review.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            seed(store, "p1", type = "subjective")
            seed(store, "p2")
            base(engine, "questionsPerRound" to 2, "extraEnabled" to false, "playMode" to "practice")

            // Bản ghi chấm bị mất (CSDL bị xóa / bản ghi hết hạn): không được chặn bé mãi ở "Đang chờ phụ huynh chấm"
            var round = startRound(engine)
            if (round.getJSONObject("question").optString("type") != "subjective") {
                // Bốc ngẫu nhiên trúng câu thường: ghi đè thẳng thành lượt câu tự luận để chuyên kiểm thử logic chờ chấm
                val rewritten = JSONObject(store.get("active_round"))
                val sub = store.questions(limit = 10).let { items -> (0 until items.length()).map { items.getJSONObject(it) }.first { it.getString("id") == "p1" } }
                rewritten.put("question", sub).put("nonce", "nonce-sub")
                store.set("active_round", rewritten.toString())
                round = rewritten
            }
            val pending = engine.answer(JSONObject().put("roundId", round.getString("id"))
                .put("nonce", round.getString("nonce")).put("text", "Đáp án").put("drawing", ""))
            check(pending.optBoolean("pending")) { "Câu tự luận phải trả về pending, thực tế $pending" }
            check(engine.status().getBoolean("awaitingReview"))
            check(engine.start().getBoolean("pending"))
            // Mô phỏng bản ghi chấm bị nơi khác xóa mất
            store.writableDatabase.delete("reviews", "id=?", arrayOf(pending.getString("reviewId")))
            val healed = engine.start()
            check(!healed.optBoolean("pending")) { "Bản ghi chấm mất rồi mà vẫn dừng ở trang chờ = trả lời một lần xong không bao giờ làm tiếp được nữa" }
            check(!JSONObject(store.get("active_round")).has("pendingReview"))
            check(engine.status().getBoolean("awaitingReview") == false)

            // Đã chấm xong nhưng chưa ghi lại vào active_round: phải tự động nối sang kết quả chấm
            val second = JSONObject(store.get("active_round"))
            val again = engine.answer(JSONObject().put("roundId", second.getString("id"))
                .put("nonce", second.getString("nonce")).put("text", "Đáp án 2").put("drawing", ""))
            val reviewId = again.getString("reviewId")
            val payload = store.review(reviewId)!!
            payload.put("state", "graded").put("score", 88.0).put("feedback", "Viết rất khá").put("gradedAt", System.currentTimeMillis())
                .put("result", JSONObject().put("correct", true).put("finished", false).put("correctIndices", JSONArray()))
            store.saveReview(payload)
            store.set("review_feedback", "")
            val reviewed = engine.start()
            check(reviewed.optBoolean("reviewed")) { "Câu đã chấm xong phải hiển thị thẳng kết quả chấm: $reviewed" }
            check(reviewed.getDouble("score") == 88.0)
            engine.acknowledgeReview(reviewId)
            val advanced = engine.start()
            check(!advanced.has("pending") && !advanced.has("reviewed")) { "Sau khi xác nhận chấm phải làm tiếp được: $advanced" }

            // Đếm ngược giải thích vẫn còn nhưng nội dung bị mất: không được 500, cũng không được treo
            TimePolicy(store) { -1 }.deadline("feedback_deadline", 60000)
            store.set("feedback_result", "")
            check(engine.status().getString("reason") == "feedback")
            val recovered = engine.start()
            check(!recovered.optBoolean("heldFeedback")) { "Khi nội dung giải thích bị mất phải hủy bỏ đếm ngược còn sót thay vì màn hình trắng" }
            check(!recovered.has("blocked"))
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }
}

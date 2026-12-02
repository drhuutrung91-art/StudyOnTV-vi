package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Đầu dò chẩn đoán tạm thời vòng hai: xác định lỗi "trả lời một lần xong không tiếp tục được / thời gian còn lại không đổi". */
object BugProbe {
    private val out = StringBuilder()
    private fun note(line: String) { out.append(line).append('\n') }
    private fun run(label: String, block: () -> Unit) {
        try { block(); note("OK   $label") } catch (e: Throwable) { note("FAIL $label :: ${e.javaClass.simpleName}: ${e.message}") }
    }
    private fun answer(round: JSONObject, selection: Int) = JSONObject().put("roundId", round.getString("id"))
        .put("nonce", round.getString("nonce")).put("selections", JSONArray().put(selection))

    private fun fresh(context: Context, name: String = "probe.db"): Pair<LocalStore, LearningEngine> {
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        return store to LearningEngine(store)
    }

    private fun seed(store: LocalStore, count: Int = 12) {
        for (i in 0 until count) store.upsertQuestion(JSONObject().put("id", "q$i").put("q", "Câu hỏi $i")
            .put("a", JSONArray(listOf("A", "B", "C", "D"))).put("k", 0).put("difficulty", 2))
    }

    /** Mô phỏng xem TV: trừ liên tục đến khi không trừ được nữa, trả về số mili-giây thực tế đã trừ */
    private fun watch(engine: LearningEngine, store: LocalStore, seconds: Int): Long {
        val before = store.get("used_ms").toLongOrNull() ?: 0
        repeat(seconds) { engine.consume(1000) }
        return (store.get("used_ms").toLongOrNull() ?: 0) - before
    }

    private fun brief(engine: LearningEngine, store: LocalStore) = buildString {
        val st = engine.status()
        append("reason=${st.getString("reason")} remaining=${st.getLong("remainingSeconds")} free=${st.getLong("freeQuotaSeconds")}")
        append(" usedMin=${st.getDouble("usedMinutes")} limit=${st.opt("todayLimitMinutes")}")
        append(" credit=${store.get("credit_ms")} used=${store.get("used_ms")} cap=${store.get("cap_adjust_ms")}")
    }

    fun run(context: Context): String {
        out.setLength(0)

        // ---------- A. used_ms sót lại từ phiên bản cũ vượt quá giới hạn hằng ngày ----------
        run("A Phiên bản cũ used_ms đã vượt giới hạn ngày (trạng thái điển hình sau nâng cấp)") {
            val (s, e) = fresh(context)
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("allDay", true)
                .put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            s.set("credit_ms", "600000")   // 10 phút thưởng tích từ phiên bản cũ
            s.set("used_ms", "3000000")    // Phiên bản cũ không giới hạn mức miễn phí, đã xem 50 phút
            note("     Trạng thái: " + brief(e, s))
            note("     Trừ thêm 10 giây: " + watch(e, s, 10) + "ms, sau đó " + brief(e, s))
            note("     start()=" + e.start().let { it.optString("blocked").ifEmpty { it.keys().asSequence().joinToString(",") } })
            s.close()
        }

        // ---------- B. used vượt giới hạn + còn sót hạn mức miễn phí ----------
        run("B used vượt giới hạn + còn sót hạn mức miễn phí") {
            val (s, e) = fresh(context)
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 10).put("allDay", true)
                .put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            s.set("credit_ms", "600000"); s.set("used_ms", "3000000"); s.set("free_quota_ms", "600000")
            note("     Trạng thái: " + brief(e, s))
            note("     Trừ thêm 10 giây: " + watch(e, s, 10) + "ms, sau đó " + brief(e, s))
            s.close()
        }

        // ---------- C. Câu tự luận chờ chấm -> chấm -> tiếp tục ----------
        run("C Toàn bộ quy trình pendingReview của câu tự luận") {
            val (s, e) = fresh(context, "probe-c.db")
            s.upsertQuestion(JSONObject().put("id", "sub").put("q", "Viết một đoạn văn").put("type", "subjective")
                .put("modelAnswer", "Đáp án tham khảo").put("rubric", "Đúng ý là được"))
            seed(s, 3)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("questionsPerRound", 2).put("extraEnabled", false)
                .put("allDay", true).put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            var round = e.start()
            // Đảm bảo câu hỏi chắc chắn là câu tự luận
            if (round.getJSONObject("question").optString("type") != "subjective") {
                val rewritten = JSONObject(s.get("active_round"))
                val sub = s.questions().let { items -> (0 until items.length()).map { items.getJSONObject(it) }.first { it.getString("id") == "sub" } }
                rewritten.put("question", sub).put("nonce", "n-sub")
                s.set("active_round", rewritten.toString())
                round = JSONObject(s.get("active_round"))
            }
            val pending = e.answer(JSONObject().put("roundId", round.getString("id")).put("nonce", round.getString("nonce"))
                .put("text", "Đáp án của tôi").put("drawing", ""))
            note("     pending=${pending.optBoolean("pending")} reviewId=${pending.optString("reviewId")} awaiting=${e.status().getBoolean("awaitingReview")}")
            note("     start()=" + e.start().let { it.optString("pending") + "/" + it.optString("blocked") })
            val reviewId = pending.getString("reviewId")
            e.grade(reviewId, 90.0, "Rất tốt", "test")
            val reviewed = e.start()
            note("     reviewed=${reviewed.optBoolean("reviewed")} finished=${reviewed.optJSONObject("result")?.optBoolean("finished")}")
            e.acknowledgeReview(reviewId)
            val next = e.start()
            note("     Sau acknowledge start()=" + next.keys().asSequence().joinToString(",") + " questionId=" + next.optJSONObject("question")?.optString("id"))
            s.close()
        }

        // ---------- D. Tiếp tục cùng một lượt sau khi dịch vụ khởi động lại ----------
        run("D Khởi tạo lại engine giữa chừng (dịch vụ khởi động lại) rồi làm tiếp") {
            val (s, e) = fresh(context, "probe-d.db")
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("questionsPerRound", 3).put("extraEnabled", false)
                .put("allDay", true).put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            var round = e.start()
            var result = e.answer(answer(round, 0))
            note("     Xong q1 answered=1 finished=${result.getBoolean("finished")}")
            val restarted = LearningEngine(s)
            val started = restarted.start()
            note("     Sau khởi động lại start()=" + started.keys().asSequence().joinToString(",") + " nonceGiốngNhau=" + (started.optString("nonce") == JSONObject(s.get("active_round")).optString("nonce")))
            round = JSONObject(s.get("active_round"))
            result = restarted.answer(answer(round, 0))
            round = if (result.getBoolean("finished")) round else result.getJSONObject("next")
            result = if (result.getBoolean("finished")) result else restarted.answer(answer(round, 0))
            note("     Làm tiếp finished=${result.getBoolean("finished")} reward=${result.optDouble("rewardMinutes")}")
            s.close()
        }

        // ---------- E. Ảnh chụp quy tắc cũ ----------
        run("E Ảnh chụp quy tắc cũ (làm hết theo ảnh chụp cũ sau khi sửa cấu hình)") {
            val (s, e) = fresh(context, "probe-e.db")
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("questionsPerRound", 3).put("extraEnabled", false)
                .put("sessionMinutes", 10).put("allDay", true).put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            var round = e.start()
            var result = e.answer(answer(round, 0))
            e.saveConfig(JSONObject().put("questionsPerRound", 5).put("dailyMinutes", 60).put("extraEnabled", true))
            val snap = JSONObject(s.get("active_round"))
            note("     answered=${snap.optInt("answered")} roundVersion=${snap.getJSONObject("rules").optInt("version")} configVersion=${s.config().getInt("version")}")
            round = snap
            result = e.answer(answer(round, 0))
            round = if (result.getBoolean("finished")) snap else result.getJSONObject("next")
            result = if (result.getBoolean("finished")) result else e.answer(answer(round, 0))
            note("     Làm tiếp finished=${result.getBoolean("finished")} reward=${result.optDouble("rewardMinutes")}")
            s.close()
        }

        // ---------- F. Cả ngày: làm xong 3 lượt -> xem TV -> có làm tiếp được nữa không ----------
        run("F Cả ngày: 3 lượt -> xem TV -> làm tiếp") {
            val (s, e) = fresh(context, "probe-f.db")
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("questionsPerRound", 1)
                .put("extraEnabled", false).put("sessionMinutes", 10).put("allDay", true)
                .put("roundsPerDay", 3).put("roundsLimitEnabled", true).put("wrongReviewSeconds", 0))
            repeat(4) { i ->
                val started = e.start()
                val step = when {
                    started.has("blocked") -> "blocked=${started.optString("blocked")}"
                    started.has("watching") -> "watching"
                    else -> {
                        val r = started
                        val result = e.answer(answer(r, 0))
                        "answered finished=${result.getBoolean("finished")} reward=${result.optDouble("rewardMinutes")}"
                    }
                }
                note("     Lần ${i + 1} start: $step | ${brief(e, s)}")
                if (!started.has("blocked")) watch(e, s, 620)
            }
            note("     Cuối cùng: " + brief(e, s))
            note("     Cuối cùng start()=" + e.start().let { if (it.has("blocked")) "blocked=" + it.optString("blocked") else it.keys().asSequence().joinToString(",") })
            s.close()
        }

        // ---------- G. feedback_deadline tồn tại nhưng feedback_result trống ----------
        run("G Có đếm ngược feedback nhưng mất nội dung") {
            val (s, e) = fresh(context, "probe-g.db")
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("allDay", true))
            TimePolicy(s) { -1 }.deadline("feedback_deadline", 60000)
            s.set("feedback_result", "")
            val started = e.start()
            note("     start()=" + started.toString().take(160))
            note("     reason=${e.status().getString("reason")} feedbackSeconds=${e.status().getLong("feedbackSeconds")}")
            s.close()
        }

        // ---------- H. Cộng/trừ giờ của phụ huynh chồng với giới hạn hằng ngày ----------
        run("H Phụ huynh cộng giờ / thu hồi thời lượng") {
            val (s, e) = fresh(context, "probe-h.db")
            seed(s)
            e.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("questionsPerRound", 1)
                .put("extraEnabled", false).put("sessionMinutes", 10).put("allDay", true)
                .put("roundsLimitEnabled", false).put("wrongReviewSeconds", 0))
            e.remote("credit", 30, "test")
            note("     +30: " + brief(e, s))
            note("     Xem 10 phút: " + watch(e, s, 600) / 60000 + " phút | " + brief(e, s))
            e.remote("credit", -30, "test")
            note("     -30: " + brief(e, s))
            note("     Xem tiếp 10 phút: " + watch(e, s, 600) / 60000 + " phút | " + brief(e, s))
            val started = e.start()
            note("     start()=" + (if (started.has("blocked")) "blocked=" + started.optString("blocked") else "round"))
            s.close()
        }

        return out.toString()
    }
}

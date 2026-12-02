package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Kiểm thử hồi quy máy trạng thái làm bài thật và lưu trữ bền vững, dùng cơ sở dữ liệu độc lập, không chạm vào bộ đề gia đình. */
object WrongAnswerNextRegression {
    fun run(context: Context) {
        val name = "wrong-answer-next-regression.db"
        context.deleteDatabase(name)
        var now = DeviceClock.read().millis
        var boot = 71
        fun openStore() = LocalStore(context, name, readBootCount = { boot },
            readClock = { DeviceClock.Reading(now, DeviceClock.Source.NETWORK) })
        var store = openStore()
        var engine = LearningEngine(store)
        fun answer(round: JSONObject, correct: Boolean) = engine.answer(JSONObject()
            .put("roundId", round.getString("id")).put("nonce", round.getString("nonce"))
            .put("selections", JSONArray().put(if (correct) 0 else 1)))
        fun expire() {
            store.set("feedback_deadline", JSONObject().put("boot", -2).put("atElapsed", 0)
                .put("untilElapsed", 0).put("until", 0).toString())
            engine.continueFeedback()
        }
        fun reset() {
            for (key in listOf("active_round", "last_answer", "feedback_result", "feedback_deadline", "credit_ms", "extra_pool", "wrong_progress")) store.set(key, "")
        }
        try {
            engine.saveConfig(JSONObject().put("playMode", "count").put("questionsPerRound", 2)
                .put("sessionMinutes", 10).put("dailyLimitEnabled", false).put("roundsLimitEnabled", false)
                .put("allDay", true).put("dailyFreeMinutes", 0).put("bootFreeMinutes", 0)
                .put("wrongReviewSeconds", 60).put("wrongFirst", true).put("spacedRepetitionEnabled", true)
                .put("spacedScope", "wrong_only").put("quizBanks", JSONArray().put("allowed"))
                .put("quizLevels", JSONArray().put("Lớp 1"))
                .put("gradeSubjects", JSONObject().put("Lớp 1", JSONArray().put("Toán"))))
            for (id in listOf("a", "b", "c", "other-bank", "other-grade", "other-subject", "disabled")) {
                store.upsertQuestion(JSONObject().put("id", id).put("q", id).put("a", JSONArray().put("Đúng").put("Sai")).put("k", 0)
                    .put("bank", if (id == "other-bank") "excluded" else "allowed")
                    .put("level", if (id == "other-grade") "Lớp 2" else "Lớp 1")
                    .put("subject", if (id == "other-subject") "Tiếng Việt" else "Toán")
                    .put("enabled", id != "disabled"))
            }
            val excluded = (0..1100).map { "missing-$it" }.toSet() + setOf("a", "b", "c", "quoted' OR 1=1 --")
            check(store.pickQuestion(banks = listOf("allowed"), levels = listOf("Lớp 1"), subjects = listOf("Toán"), excludeIds = excluded) == null) {
                "Lọc trùng phạm vi lớn không được vượt giới hạn tham số SQLite cũ, ID chứa dấu nháy không được làm thay đổi truy vấn"
            }
            val legacy = engine.start()
            val legacyWrong = answer(legacy, false)
            check(!legacyWrong.getJSONObject("status").optBoolean("autoFeedbackPending"))
            check(legacyWrong.getJSONObject("next").getJSONObject("question").getString("id") == legacy.getJSONObject("question").getString("id")) {
                "Cấu hình cũ phải giữ luyện lại đúng câu gốc ở chế độ count"
            }
            expire(); reset()
            engine.saveConfig(JSONObject().put("wrongAnswerNext", true))
            val start = engine.start()
            val firstId = start.getJSONObject("question").getString("id")
            val wrong = answer(start, false)
            val second = wrong.getJSONObject("next")
            val secondId = second.getJSONObject("question").getString("id")
            check(firstId != secondId) { "Sau khi bật, trả lời sai phải đổi câu; ưu tiên câu sai/ôn tập không được chọn lại câu gốc" }
            check(wrong.getBoolean("wrongAnswerNext"))
            check(second.getInt("answered") == 1 && second.getInt("correct") == 0)
            check((store.get("credit_ms", "0").toLongOrNull() ?: 0L) == 0L)
            check(wrong.getJSONObject("status").getLong("extraPool") == 0L) { "Chế độ count vẫn không cộng dồn nhóm luyện thêm" }
            val nonce = second.getString("nonce")
            check(answer(start, false).getJSONObject("next").getString("nonce") == nonce) { "Thử lại cùng một yêu cầu không được quyết toán trùng" }
            try { engine.continueFeedback(); error("Không thể chuyển tiếp trước khi hết hạn xem giải thích") } catch (_: IllegalArgumentException) { }
            val deadline = store.get("feedback_deadline")
            // Mô phỏng khôi phục theo mốc thời gian bền vững sau khởi động lại, đẩy thẳng đồng hồ kiểm soát được mà không chờ thời gian thực.
            boot++; now += 17_000
            store.close(); store = openStore(); engine = LearningEngine(store)
            val held = engine.start()
            check(held.getBoolean("heldFeedback") && held.getJSONObject("result").getBoolean("wrongAnswerNext"))
            check(held.getJSONObject("result").getJSONObject("next").getString("nonce") == nonce)
            check(!held.getJSONObject("question").has("k"))
            check(store.get("feedback_deadline") == deadline) { "Khởi tạo lại không được đặt lại thời hạn xem giải thích" }
            check(held.getJSONObject("status").getLong("feedbackSeconds") == 43L)
            now += 42_000
            check(engine.status().getLong("feedbackSeconds") == 1L)
            try { engine.continueFeedback(); error("Còn 1 giây vẫn không thể chuyển tiếp") } catch (_: IllegalArgumentException) { }
            now += 1_000
            check(engine.status().getLong("feedbackSeconds") == 0L)
            // Lượt đang diễn ra dùng công tắc lúc bắt đầu, phụ huynh sửa chỉ ảnh hưởng lượt mới.
            engine.saveConfig(JSONObject().put("wrongAnswerNext", false).put("wrongReviewSeconds", 0))
            expire()
            val third = answer(second, false).getJSONObject("next")
            val thirdId = third.getJSONObject("question").getString("id")
            check(setOf(firstId, secondId, thirdId) == setOf("a", "b", "c")) { "Ưu tiên câu chưa xuất hiện trong lượt này, không được vượt ra ngoài phạm vi bộ đề/khối lớp/môn học/trạng thái bật" }
            expire()
            val cycled = answer(third, false).getJSONObject("next")
            check(cycled.getJSONObject("question").getString("id") != thirdId) { "Khi hết phạm vi cho phép xoay vòng, nhưng không được trùng câu liên tiếp" }
            expire()
            val right = answer(cycled, true)
            check(!right.getBoolean("finished") && right.getJSONObject("next").getInt("correct") == 1)
            val done = answer(right.getJSONObject("next"), true)
            check(done.getBoolean("finished") && done.getDouble("rewardMinutes") == 10.0) { "Đổi câu không ảnh hưởng số câu đúng tích lũy và phần thưởng cuối cùng" }
            check(store.get("active_round").isEmpty())

            reset()
            engine.saveConfig(JSONObject().put("wrongAnswerNext", true).put("wrongReviewSeconds", 0))
            for (id in listOf("b", "c")) store.setEnabled(listOf(id), false)
            val only = answer(engine.start(), false)
            check(only.getJSONObject("next").getJSONObject("question").getString("id") == "a")
            check(only.getBoolean("repeatedQuestion")) { "Khi chỉ có 1 câu khả dụng phải báo rõ tiếp tục câu gốc" }
            check(only.getJSONObject("status").getLong("feedbackSeconds") == 0L)
            engine.continueFeedback()
            val sibling = store.createChild("Bé khác").getString("id")
            engine.switchChild(sibling)
            engine.saveConfig(JSONObject().put("wrongAnswerNext", false))
            store.close(); store = openStore(); engine = LearningEngine(store)
            check(!store.config().getBoolean("wrongAnswerNext"))
            engine.switchChild(LocalStore.DEFAULT_CHILD)
            check(store.config().getBoolean("wrongAnswerNext")) { "Cấu hình phải được lưu bền vững theo từng bé" }

            reset()
            engine.saveConfig(JSONObject().put("playMode", "round").put("questionsPerRound", 1)
                .put("extraEnabled", false).put("wrongReviewSeconds", 0))
            val failed = answer(engine.start(), false)
            check(failed.getBoolean("finished") && !failed.getBoolean("passed") && !failed.has("next"))
            check(failed.getBoolean("wrongAnswerNext")) { "Trả lời sai câu cuối vẫn phải tự động vào trang tổng kết" }

            reset()
            engine.saveConfig(JSONObject().put("playMode", "round").put("questionsPerRound", 1)
                .put("extraEnabled", true).put("wrongThreshold", 1).put("extraQuestions", 2))
            val extraWrong = answer(engine.start(), false)
            check(extraWrong.getJSONObject("status").getLong("extraPool") == 2L)
            reset()
            engine.saveConfig(JSONObject().put("playMode", "streak"))
            val streakWrong = answer(engine.start(), false)
            check(streakWrong.getJSONObject("next").getInt("streak") == 0)
            val extraStart = answer(streakWrong.getJSONObject("next"), true).getJSONObject("next")
            check(extraStart.getBoolean("extra"))
            val extraNext = answer(extraStart, true)
            check(extraNext.getJSONObject("status").getLong("extraPool") == 1L) { "Trả lời đúng câu luyện thêm vẫn chỉ trừ 1 câu" }

            store.setEnabled(listOf("a", "b", "c"), false)
            store.upsertQuestion(JSONObject().put("id", "subjective").put("q", "Hãy nêu lý do")
                .put("type", "subjective").put("modelAnswer", "Đáp án tham khảo").put("tip", "Giải thích gốc")
                .put("bank", "allowed").put("level", "Lớp 1").put("subject", "Toán"))
            for (seconds in listOf(0, 60)) {
                reset()
                store.setEnabled(listOf("b"), false)
                engine.saveConfig(JSONObject().put("playMode", "count").put("questionsPerRound", 2)
                    .put("extraEnabled", false).put("wrongReviewSeconds", seconds).put("supervisionEnabled", seconds > 0))
                val subjectRound = engine.start(JSONObject().put("forceStart", true))
                val pending = engine.answer(JSONObject().put("roundId", subjectRound.getString("id"))
                    .put("nonce", subjectRound.getString("nonce")).put("text", "Bài làm của bé"))
                val reviewId = pending.getString("reviewId")
                store.setEnabled(listOf("b"), true)
                engine.grade(reviewId, 20.0, "Vui lòng bổ sung các bước tính", "parent")
                store.close(); store = openStore(); engine = LearningEngine(store)
                check(engine.status().getBoolean("autoFeedbackPending")) { "Sau khi chấm xong phải gắn cờ chờ phản hồi tự động cho trang học thuần túy" }
                val savedFeedback = store.get("feedback_result")
                val savedDeadline = store.get("feedback_deadline")
                store.set("feedback_result", if (seconds == 0) "{}" else JSONObject(savedFeedback).put("question", JSONObject.NULL).toString())
                check(!engine.status().getBoolean("autoFeedbackPending"))
                val recoveredReview = engine.start(JSONObject().put("forceStart", true))
                check(recoveredReview.getBoolean("reviewed") && recoveredReview.getString("reviewId") == reviewId) {
                    "Khi thiếu ảnh chụp giải thích phải lùi về kết quả chấm bài, không đệ quy lặp lại hoặc làm mất bản ghi chấm"
                }
                check(store.review(reviewId)?.getString("state") == "graded")
                store.set("feedback_result", savedFeedback); store.set("feedback_deadline", savedDeadline)
                val reviewedWrong = engine.start()
                check(reviewedWrong.optBoolean("heldFeedback")) { "Chấm sai cũng phải vào quy trình giải thích tự động, bao gồm cả 0 giây" }
                val feedback = reviewedWrong.getJSONObject("result")
                check(feedback.getBoolean("wrongAnswerNext") && feedback.getString("reviewId") == reviewId)
                check(feedback.getString("tip").contains("Vui lòng bổ sung các bước tính") && feedback.getString("tip").contains("Giải thích gốc"))
                check(feedback.getJSONObject("next").getJSONObject("question").getString("id") == "b")
                if (seconds > 0) {
                    try { engine.continueFeedback(); error("Không thể chuyển tiếp trước khi hết hạn giải thích chấm bài") } catch (_: IllegalArgumentException) { }
                    boot++; now += 60_000
                    check(engine.start().getBoolean("heldFeedback")) { "Thông báo chấm bài vẫn cần được xác nhận đúng sau khi hết hạn" }
                }
                engine.continueFeedback()
                check(store.get("review_feedback").isEmpty()) { "Sau khi tự động chuyển tiếp không được bật lại cùng một phản hồi chấm bài" }
                check(!engine.status().getBoolean("autoFeedbackPending"))
                check(engine.start(JSONObject().put("forceStart", true)).getJSONObject("question").getString("id") == "b")
            }

            store.setEnabled(listOf("subjective"), false)
            store.setEnabled(listOf("a", "b"), true)
            for (freeOverride in listOf(false, true)) {
                reset()
                engine.saveConfig(JSONObject().put("supervisionEnabled", freeOverride).put("wrongReviewSeconds", 60))
                if (freeOverride) engine.remote("indefinite", 0, "test")
                val ordinary = answer(engine.start(JSONObject().put("forceStart", true)), false)
                check(ordinary.getJSONObject("status").getBoolean("autoFeedbackPending")) {
                    "Giải thích tự động của câu thông thường cũng phải gắn cờ chờ khôi phục, không để trang chủ học thuần túy/chế độ tự do nuốt mất"
                }
                store.close(); store = openStore(); engine = LearningEngine(store)
                val restored = engine.start()
                check(restored.getBoolean("heldFeedback"))
                check(restored.getJSONObject("result").getJSONObject("next").getString("nonce") == ordinary.getJSONObject("next").getString("nonce"))
                expire()
                check(!engine.status().getBoolean("autoFeedbackPending"))
            }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }
}

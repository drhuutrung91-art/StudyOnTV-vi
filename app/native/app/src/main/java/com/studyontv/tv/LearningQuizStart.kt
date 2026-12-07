package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Kế hoạch máy trạng thái thuần túy cho tự đánh giá thẻ ghi nhớ: hoàn tất khớp vòng học, quyền thuộc bộ thẻ và kiểm tra chống trùng lặp lũy đẳng trong cùng vòng trước khi ghi DB. */
internal fun planFlashcardRateImpl(
    round: JSONObject?,
    roundId: String,
    qid: String,
    quality: Int
): LearningEngine.Companion.FlashcardRatePlan {
    val q = quality.coerceIn(1, 5)
    val correct = q >= 3
    if (roundId.isNotEmpty()) {
        require(round != null && round.optString("id") == roundId) { "Nhiệm vụ đã được cập nhật, vui lòng tải lại" }
    }
    if (round == null) {
        return LearningEngine.Companion.FlashcardRatePlan(q, correct, alreadyRated = false, finished = false, emptyList(), emptyList(), 0)
    }
    val deck = round.optJSONArray("studyDeck")
    val deckIds = LinkedHashSet<String>()
    if (deck != null) {
        for (i in 0 until deck.length()) {
            val id = deck.optJSONObject(i)?.optString("id").orEmpty()
            if (id.isNotEmpty()) deckIds.add(id)
        }
    }
    if (deckIds.isNotEmpty()) {
        require(qid in deckIds) { "Câu hỏi này không nằm trong lượt thẻ ghi nhớ hiện tại" }
    }
    val ratedArr = round.optJSONArray("ratedIds") ?: JSONArray()
    val ratedSet = LinkedHashSet<String>()
    for (i in 0 until ratedArr.length()) {
        val id = ratedArr.optString(i)
        if (id.isNotEmpty()) ratedSet.add(id)
    }
    val correctArr = round.optJSONArray("ratedCorrectIds") ?: JSONArray()
    val correctSet = LinkedHashSet<String>()
    for (i in 0 until correctArr.length()) {
        val id = correctArr.optString(i)
        if (id.isNotEmpty()) correctSet.add(id)
    }
    if (qid in ratedSet) {
        return LearningEngine.Companion.FlashcardRatePlan(q, correct, alreadyRated = true, finished = false, ratedSet.toList(), correctSet.toList(), deckIds.size)
    }
    ratedSet.add(qid)
    if (correct) correctSet.add(qid) else correctSet.remove(qid)
    val finished = round.optString("focus") == "memorize" && deckIds.isNotEmpty() && ratedSet.containsAll(deckIds)
    return LearningEngine.Companion.FlashcardRatePlan(q, correct, alreadyRated = false, finished = finished, ratedSet.toList(), correctSet.toList(), deckIds.size)
}

internal fun LearningEngine.startImpl(options: JSONObject): JSONObject {
    val st = status()
    val c = store.config()
    val supervision = c.optBoolean("supervisionEnabled", true)
    val requestedLevel = options.optString("level").trim().takeIf { it.isNotEmpty() }
    val requestedSubject = options.optString("subject").trim()
    val requestedBank = options.optString("bank").trim()
    val focus = options.optString("focus").trim()
    require(focus in listOf("", "due", "wrong", "memorize", "quiz")) { "Chế độ học không xác định" }
    val explicitStudy = options.optBoolean("forceStart", false) || focus.isNotEmpty() ||
        requestedSubject.isNotEmpty() || requestedBank.isNotEmpty() || options.has("memorizeFirst")
    val wantMemorizeFirst = when {
        focus == "memorize" -> true
        options.has("memorizeFirst") -> options.optBoolean("memorizeFirst")
        else -> c.optBoolean("memorizeFirst", false)
    }

    if (st.getString("reason") == "feedback" ||
        (st.optBoolean("autoFeedbackPending") && st.getString("reason") !in listOf("locked", "rest"))) {
        val held = try { JSONObject(store.get("feedback_result").takeIf { it.isNotEmpty() } ?: "{}") } catch (_: Exception) { JSONObject() }
        if (held.optJSONObject("question") == null) {
            store.set("feedback_deadline", "")
            store.set("feedback_result", "")
            return start(options)
        }
        return held.put("heldFeedback", true).put("status", st)
    }
    if (supervision && st.getString("reason") in listOf("locked", "rest")) {
        return JSONObject().put("blocked", st.getString("reason")).put("status", st)
    }
    if (supervision && !explicitStudy && st.optBoolean("free") && c.getString("playMode") != "practice") {
        return JSONObject().put("free", true).put("status", st).put("study", store.studySummary())
    }
    val feedbackId = store.get("review_feedback")
    val feedback = feedbackId.takeIf { it.isNotEmpty() }?.let { store.review(it) }
    if (feedback?.optString("state") == "graded") return JSONObject().put("reviewed", true).put("status", st)
        .put("reviewId", feedbackId).put("score", feedback.getDouble("score"))
        .put("feedback", feedback.optString("feedback")).put("result", feedback.getJSONObject("result"))
    if (supervision && !explicitStudy && c.getString("playMode") != "practice" && st.getString("reason") in listOf("quota", "rounds", "schedule", "bedtime")) {
        return JSONObject().put("blocked", st.getString("reason")).put("status", st)
    }
    val hasWatchQuota = st.optLong("remainingSeconds") > 0L || st.optLong("freeQuotaSeconds") > 0L
    if (supervision && !explicitStudy && hasWatchQuota && c.getString("playMode") != "practice") {
        return JSONObject().put("watching", true).put("status", st).put("study", store.studySummary())
    }
    var round = active()
    healPendingReview(round)
    if (!explicitStudy && round == null && supervision && videos.wanted(c)) {
        return JSONObject().put("videoLesson", videos.start(c)).put("status", st)
    }
    if (round?.has("pendingReview") == true) {
        return JSONObject().put("pending", true).put("reviewId", round.getString("pendingReview")).put("status", st)
    }
    if (round != null && round.optInt("answered") == 0 && round.optJSONObject("rules")?.optInt("version") != c.optInt("version")) {
        round = null
    }
    // Tự học (chọn chuyên đề khác từ trang chủ học tập khi không bị kiểm soát hoặc lúc rảnh) cho phép đổi chuyên đề; nhiệm vụ đang làm dở trong lúc bắt buộc mở khóa thì không cho reset để trốn bài
    if (round != null && explicitStudy && (!supervision || round.optBoolean("voluntary"))) {
        val changed = (focus.isNotEmpty() && focus != round.optString("focus")) ||
            requestedSubject != round.optString("subjectFilter") ||
            requestedBank != round.optString("bankFilter") ||
            (options.has("memorizeFirst") && wantMemorizeFirst != round.optBoolean("memorizeFirst"))
        if (changed) round = null
    }

    val voluntary = !supervision || st.optBoolean("free") || hasWatchQuota ||
        st.getString("reason") in listOf("quota", "rounds", "schedule", "bedtime")
    val desiredMode = if (voluntary && c.getString("playMode") == "practice" && !wantMemorizeFirst && focus.isEmpty()) "practice"
        else if (voluntary && focus.isNotEmpty()) "round"
        else c.getString("playMode")

    if (round == null || (!round.optBoolean("voluntary") && round.optString("mode") != c.getString("playMode"))) {
        var selectedLevel = ""
        val subjects = if (requestedSubject.isNotEmpty()) listOf(requestedSubject) else scopeValues(c, "quizSubjects")
        val hasExplicitSubject = requestedSubject.isNotEmpty()
        val banks = effectiveBanks(c, requestedBank)
        val allowedLevels = scopeValues(c, "quizLevels")
        val gradeSubjects = LocalStore.parseGradeSubjects(c.optJSONObject("gradeSubjects"))
        if (c.optBoolean("childSelectLevel")) {
            val choices = store.distinctLevels(
                allowedLevels = allowedLevels,
                subjects = subjects,
                banks = banks,
                gradeSubjects = gradeSubjects,
                explicitSubjectFilter = hasExplicitSubject
            )
            if (choices.isEmpty()) {
                val hasScopeFilters = subjects.isNotEmpty() || allowedLevels.isNotEmpty() || banks.isNotEmpty() || gradeSubjects.isNotEmpty()
                val anyTagged = hasScopeFilters && store.distinctLevels().isNotEmpty()
                throw IllegalArgumentException(
                    if (anyTagged) "Tổ hợp bộ đề, môn học và khối lớp đang chọn hiện không có câu hỏi nào đang bật, vui lòng kiểm tra lại lựa chọn bộ đề và khối lớp trong kế hoạch học tập hoặc xác nhận câu hỏi chưa bị tạm dừng"
                    else "Vui lòng gắn thẻ khối lớp cho các câu hỏi đang bật trước, hoặc tắt tùy chọn trẻ tự chọn khối lớp"
                )
            }
            if (requestedLevel == null && choices.size > 1) return JSONObject().put("chooseLevel", JSONArray(choices)).put("status", st)
            selectedLevel = requestedLevel ?: choices.single()
            require(selectedLevel in choices) { "Vui lòng chọn khối lớp được phụ huynh cho phép" }
        }

        if (focus == "wrong") {
            val sampleWrong = store.pickQuestion(
                subjects = subjects, levels = allowedLevels, selectedLevel = selectedLevel,
                banks = banks, onlyWrong = true,
                gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject
            )
            if (sampleWrong == null) {
                return JSONObject().put("wrongEmpty", true).put("status", st).put("study", store.studySummary())
            }
        }

        round = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("mode", desiredMode)
            .put("voluntary", voluntary)
            .put("focus", focus)
            .put("subjectFilter", requestedSubject)
            .put("bankFilter", requestedBank)
            .put("memorizeFirst", wantMemorizeFirst)
            .put("level", selectedLevel)
            .put("target", c.getInt("questionsPerRound"))
            .put("answered", 0).put("correct", 0)
            .put("streak", 0).put("earnedMs", 0).put("rules", c)

        if (wantMemorizeFirst) {
            val deckCount = c.getInt("questionsPerRound").coerceIn(1, 20)
            val spaced = c.optBoolean("spacedRepetitionEnabled") || focus in listOf("due", "memorize")
            val spacedWrongOnly = c.optString("spacedScope") == "wrong_only"
            val deck = when {
                focus == "wrong" -> store.pickDeck(deckCount, subjects, allowedLevels, selectedLevel, banks, spaced = spaced, spacedWrongOnly = spacedWrongOnly, wrongFirst = true, onlyWrong = true, gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject)
                focus == "due" && spacedWrongOnly -> store.pickDeck(deckCount, subjects, allowedLevels, selectedLevel, banks, spaced = true, spacedWrongOnly = true, missedOnly = true, gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject)
                    .takeIf { it.length() > 0 }
                    ?: store.pickDeck(deckCount, subjects, allowedLevels, selectedLevel, banks, spaced = true, spacedWrongOnly = true, coverageFirst = c.optBoolean("coverageFirst"), newFirst = c.optBoolean("newFirst"), gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject)
                else -> store.pickDeck(deckCount, subjects, allowedLevels, selectedLevel, banks, spaced = spaced, spacedWrongOnly = spacedWrongOnly, wrongFirst = c.optBoolean("wrongFirst"), coverageFirst = c.optBoolean("coverageFirst"), newFirst = c.optBoolean("newFirst"), gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject)
            }
            require(deck.length() > 0) {
                if (subjects.isNotEmpty() || allowedLevels.isNotEmpty() || banks.isNotEmpty() || gradeSubjects.isNotEmpty())
                    "Phạm vi làm bài hiện tại không có câu hỏi nào, vui lòng kiểm tra môn học / khối lớp của bộ đề hoặc điều chỉnh phạm vi"
                else "Bộ đề trống, vui lòng nhờ phụ huynh thêm câu hỏi"
            }
            round.put("target", deck.length())
                .put("studyPhase", "memorize")
                .put("studyDeck", deck)
                .put("deckIndex", -1)
                .put("ratedIds", JSONArray())
                .put("ratedCorrectIds", JSONArray())
                .put("question", deck.getJSONObject(0))
                .put("nonce", UUID.randomUUID().toString())
        } else {
            round.put("studyPhase", "quiz")
            nextQuestion(round)
        }
        store.set("active_round", round.toString())
    }
    return publicRound(round)
}

/** Sau khi học thuộc xong ở chế độ "học trước kiểm tra sau" thì chuyển sang giai đoạn kiểm tra nhanh đóng sách (ở chế độ chỉ thẻ ghi nhớ cũng có thể kết thúc thẳng lượt học nhóm này). */
internal fun LearningEngine.memorizedImpl(roundId: String): JSONObject {
    val round = active() ?: return JSONObject().put("error", "round_missing")
    if (roundId.isNotEmpty()) require(round.optString("id") == roundId) { "Nhiệm vụ đã được cập nhật, vui lòng tải lại" }
    if (round.optString("focus") == "memorize") {
        val deckLen = round.optJSONArray("studyDeck")?.length() ?: 0
        val correctLen = round.optJSONArray("ratedCorrectIds")?.length() ?: deckLen
        store.logEvent("quiz", JSONObject().put("native", true).put("memorize", true).put("total", deckLen).put("correct", correctLen).put("passed", true))
        store.set("active_round", "")
        publishNavigation()
        return JSONObject().put("ok", true).put("finished", true).put("status", status()).put("study", store.studySummary())
    }
    if (round.optString("studyPhase") == "memorize") {
        round.put("studyPhase", "quiz").put("deckIndex", -1)
        nextQuestion(round)
        store.set("active_round", round.toString())
        store.logEvent("memorize_completed", JSONObject().put("roundId", round.optString("id")))
    }
    return publicRound(round)
}

/** Tự đánh giá thẻ ghi nhớ kiểu Anki: 1=Học lại (10 phút), 3=Khó, 4=Tốt, 5=Dễ. */
internal fun LearningEngine.rateFlashcardImpl(roundId: String, qid: String, quality: Int): JSONObject {
    require(qid.isNotBlank() && store.questionExists(qid)) { "Câu hỏi không tồn tại" }
    val round = active()
    val plan = LearningEngine.planFlashcardRate(round, roundId, qid, quality)
    if (plan.alreadyRated) {
        return JSONObject()
            .put("ok", true)
            .put("alreadyRated", true)
            .put("finished", false)
            .put("intervals", store.previewIntervals(qid))
            .put("status", status())
            .put("study", store.studySummary())
    }
    val db = store.writableDatabase
    db.beginTransaction()
    try {
        store.presented(qid)
        store.recordProgress(qid, plan.quality)
        store.answered(qid, plan.correct)
        store.logEvent("flashcard", JSONObject().put("qid", qid).put("quality", plan.quality).put("correct", plan.correct))

        if (round != null) {
            round.put("ratedIds", JSONArray(plan.updatedRatedIds))
            round.put("ratedCorrectIds", JSONArray(plan.updatedCorrectIds))

            if (plan.finished) {
                store.logEvent("quiz", JSONObject().put("native", true).put("memorize", true)
                    .put("total", plan.deckSize).put("correct", plan.updatedCorrectIds.size).put("passed", true))
                store.set("active_round", "")
                db.setTransactionSuccessful()
                return JSONObject()
                    .put("ok", true)
                    .put("finished", true)
                    .put("intervals", store.previewIntervals(qid))
                    .put("status", status())
                    .put("study", store.studySummary())
            }
            store.set("active_round", round.toString())
        }
        db.setTransactionSuccessful()
        return JSONObject()
            .put("ok", true)
            .put("finished", false)
            .put("intervals", store.previewIntervals(qid))
            .put("status", status())
            .put("study", store.studySummary())
    } finally {
        db.endTransaction()
        publishNavigation()
    }
}

internal fun LearningEngine.videoProgressImpl(id: String, playing: Boolean): JSONObject {
    val state = status()
    require(state.optString("reason") !in listOf("locked", "rest", "schedule", "bedtime", "quota", "rounds", "feedback")) { "Hiện tạm thời không thể học qua video" }
    return videos.progress(id, playing)
}

internal fun LearningEngine.completeVideoImpl(id: String): JSONObject {
    videoProgress(id, false)
    val db = store.writableDatabase
    db.beginTransaction()
    try {
        videos.complete(id)
        val config = store.config()
        val supervision = config.optBoolean("supervisionEnabled", true)
        val grant = if (!supervision) 0L else minOf(
            config.optLong("sessionMinutes", 10) * 60000,
            (time.dailyLimit(limitConfig(config)) - number("used_ms") - number("credit_ms") - freeBalance()).coerceAtLeast(0)
        )
        if (grant > 0) put("credit_ms", number("credit_ms") + grant)
        store.logEvent("quiz", JSONObject().put("native", true).put("video", true).put("total", 0).put("correct", 0).put("passed", true))
        if (supervision) store.logEvent("quiz_pass", JSONObject().put("roundId", id).put("minutes", grant / 60000.0).put("video", true))
        val result = JSONObject().put("rewardMinutes", grant / 60000.0).put("status", status())
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction(); publishNavigation() }
}

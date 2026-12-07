package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal fun LearningEngine.active(): JSONObject? =
    store.get("active_round").takeIf { it.isNotEmpty() }?.let { JSONObject(it) }

internal fun LearningEngine.healPendingReview(round: JSONObject?) {
    val id = round?.optString("pendingReview")?.takeIf { it.isNotEmpty() } ?: return
    val review = store.review(id)
    val state = review?.optString("state") ?: "missing"
    if (state == "pending") return
    round.remove("pendingReview")
    store.set("active_round", round.toString())
    if (state == "graded") store.set("review_feedback", id)
    store.logEvent("review_healed", JSONObject().put("id", id).put("state", state))
    Diag.warn("Quiz", "pendingReview đã hết hiệu lực ($state), tự động khôi phục id=$id")
}

/** Vá lại vòng học đang diễn ra sau khi phụ huynh xóa hoặc tạm dừng câu hỏi: khi câu hỏi trên tay bé hết hiệu lực thì đổi ngay sang câu khả dụng và tăng quiz_generation. */
internal fun LearningEngine.repairActiveRound(removed: Set<String>, allCleared: Boolean): Boolean {
    val round = active() ?: return false
    val question = round.optJSONObject("question")
    val pendingId = round.optString("pendingReview")
    val reviewQuestionId = pendingId.takeIf { it.isNotEmpty() }?.let { store.review(it) }?.optJSONObject("question")?.optString("id") ?: ""
    val deck = round.optJSONArray("studyDeck")
    val deckHit = deck != null && (allCleared || (0 until deck.length()).any { deck.optJSONObject(it)?.optString("id") in removed })
    val hit = allCleared || deckHit || (question != null && question.optString("id") in removed) || (reviewQuestionId.isNotEmpty() && reviewQuestionId in removed)
    if (!hit) return false
    if (pendingId.isNotEmpty()) {
        store.review(pendingId)?.let { review ->
            if (review.optString("state") == "pending") {
                review.put("state", "skipped").put("feedback", "Phụ huynh đã xóa câu hỏi này")
                store.saveReview(review)
            }
        }
        round.remove("pendingReview")
    }
    if (deck != null) {
        val filtered = JSONArray()
        if (!allCleared) {
            for (i in 0 until deck.length()) {
                val card = deck.optJSONObject(i) ?: continue
                if (card.optString("id") !in removed) filtered.put(card)
            }
        }
        if (filtered.length() == 0) {
            round.remove("studyDeck")
            round.put("studyPhase", "quiz")
        } else {
            round.put("studyDeck", filtered)
            round.put("target", minOf(round.optInt("target", filtered.length()), filtered.length()))
            if (round.optString("studyPhase") == "memorize") {
                round.put("question", filtered.getJSONObject(0)).put("nonce", UUID.randomUUID().toString())
                store.set("active_round", round.toString())
                put("quiz_generation", number("quiz_generation") + 1)
                return true
            }
        }
    }
    val replaced = try { nextQuestion(round); true } catch (e: Exception) {
        Diag.warn("Quiz", "Câu hỏi đã bị xóa hết hoặc tạm dừng toàn bộ, hủy lượt đang diễn ra: ${e.message}")
        false
    }
    if (replaced) {
        store.set("active_round", round.toString())
        store.logEvent("round_replaced", JSONObject().put("reason", "questions_deleted"))
    } else {
        for (key in listOf("active_round", "last_answer", "feedback_result", "feedback_deadline", "review_feedback")) store.set(key, "")
        store.logEvent("round_cleared", JSONObject().put("reason", "questions_deleted"))
    }
    put("quiz_generation", number("quiz_generation") + 1)
    return true
}

internal fun LearningEngine.deleteQuestionsImpl(ids: List<String>): Int {
    val db = store.writableDatabase
    var committed = false
    val deleted: Int
    db.beginTransaction()
    try {
        deleted = store.deleteQuestions(ids)
        repairActiveRound(ids.toSet(), false)
        db.setTransactionSuccessful()
        committed = true
    } finally { db.endTransaction(); publishNavigation() }
    if (committed) store.pruneMedia()
    return deleted
}

internal fun LearningEngine.setQuestionsEnabledImpl(ids: List<String>, enabled: Boolean): Int {
    val db = store.writableDatabase
    val updated: Int
    db.beginTransaction()
    try {
        updated = store.setEnabled(ids, enabled)
        if (!enabled) repairActiveRound(ids.toSet(), false)
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); publishNavigation() }
    return updated
}

internal fun LearningEngine.onExternalQuestionsRemovedImpl(ids: Set<String>): Boolean {
    if (ids.isEmpty()) return false
    val db = store.writableDatabase
    val repaired: Boolean
    db.beginTransaction()
    try {
        repaired = repairActiveRound(ids, false)
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); publishNavigation() }
    return repaired
}

internal fun LearningEngine.clearQuestionsImpl(bank: String?): Int {
    val db = store.writableDatabase
    var committed = false
    val deleted: Int
    db.beginTransaction()
    try {
        val removed = if (bank == null) emptySet() else store.idsInBank(bank).toSet()
        deleted = if (bank == null) store.clearQuestions() else store.deleteQuestions(removed.toList())
        repairActiveRound(removed, bank == null)
        db.setTransactionSuccessful()
        committed = true
    } finally { db.endTransaction(); publishNavigation() }
    if (committed) store.pruneMedia()
    return deleted
}

internal fun scopeValues(config: JSONObject, key: String): List<String> {
    val array = config.optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }
}

internal fun effectiveSubjects(config: JSONObject, round: JSONObject): List<String> {
    val specific = round.optString("subjectFilter").trim()
    return if (specific.isNotEmpty()) listOf(specific) else scopeValues(config, "quizSubjects")
}

internal fun LearningEngine.effectiveBanks(config: JSONObject, requestedBank: String): List<String> {
    if (requestedBank.isNotEmpty()) return listOf(requestedBank)
    val selected = scopeValues(config, "quizBanks")
    // Trang cài đặt chỉ hiển thị bộ đề còn câu hỏi; nếu tất cả bộ đề đã chọn đều bị xóa sạch thì tự mở về toàn bộ kho đề (#217)
    return if (store.hasQuestionsInBanks(selected)) selected else emptyList()
}

internal fun LearningEngine.nextQuestion(round: JSONObject, afterWrong: Boolean = false) {
    val config = store.config()
    val subjects = effectiveSubjects(config, round)
    val hasExplicitSubject = round.optString("subjectFilter").trim().isNotEmpty()
    val levels = scopeValues(config, "quizLevels")
    val selectedLevel = round.optString("level")
    val banks = effectiveBanks(config, round.optString("bankFilter").trim())
    val gradeSubjects = LocalStore.parseGradeSubjects(config.optJSONObject("gradeSubjects"))
    val focus = round.optString("focus")
    val spaced = config.optBoolean("spacedRepetitionEnabled") || focus == "due"
    val spacedWrongOnly = config.optString("spacedScope") == "wrong_only"
    val wrongFirst = config.optBoolean("wrongFirst") || focus == "wrong"
    val coverageFirst = config.optBoolean("coverageFirst")
    val newFirst = config.optBoolean("newFirst")

    val supervisionEnabled = config.optBoolean("supervisionEnabled", true)
    val extraStage = LearningEngine.isExtraStage(round, number("extra_pool"), supervisionEnabled)
    val last = round.optJSONObject("question")?.optString("id")?.takeIf { it.isNotEmpty() }

    fun present(question: JSONObject) {
        val presented = if (config.optBoolean("shuffleOptions")) QuestionOptions.shuffled(question) else JSONObject(question.toString())
        store.presented(presented.getString("id"))
        round.put("question", presented).put("nonce", UUID.randomUUID().toString()).put("extra", extraStage)
        if (round.getJSONObject("rules").optBoolean("wrongAnswerNext")) {
            val seen = scopeValues(round, "presentedIds").toMutableSet()
            seen.add(presented.getString("id"))
            round.put("presentedIds", JSONArray(seen.toList()))
        }
    }

    if (afterWrong) {
        val seen = scopeValues(round, "presentedIds").toMutableSet()
        if (last != null) seen.add(last)
        // Đổi câu sau khi làm sai vẫn tuân thủ thứ tự ưu tiên của phụ huynh (như ưu tiên câu mới), đồng thời loại trừ các câu vừa xuất hiện
        fun nextAfterWrong(excluded: Set<String>) = store.pickQuestion(
            subjects = subjects, levels = levels, selectedLevel = selectedLevel, banks = banks,
            spaced = spaced, spacedWrongOnly = spacedWrongOnly,
            wrongFirst = wrongFirst, coverageFirst = coverageFirst, newFirst = newFirst,
            gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject, excludeIds = excluded
        )
        val unseen = nextAfterWrong(seen)
        val question = unseen ?: nextAfterWrong(setOfNotNull(last)) ?: nextAfterWrong(emptySet())
        if (question != null) {
            // Sau khi duyệt hết phạm vi thì bắt đầu lượt duyệt tiếp theo; vẫn giữ lại câu vừa trả lời sai để tránh vòng mới ra liên tiếp cùng một câu.
            if (unseen == null) round.put("presentedIds", JSONArray(listOfNotNull(last)))
            present(question)
            return
        }
        throw IllegalArgumentException("Phạm vi làm bài hiện tại không có câu hỏi nào, vui lòng nhờ phụ huynh thêm câu hỏi hoặc điều chỉnh phạm vi")
    }

    // Sau khi chế độ "học trước kiểm tra sau" bước vào giai đoạn kiểm tra nhanh, kiểm tra lần lượt từng câu theo bộ thẻ vừa học; chỉ khi kích hoạt luyện thêm câu sai mới quay lại ngân hàng đề lấy bù ngẫu nhiên
    val deck = round.optJSONArray("studyDeck")
    if (!extraStage && round.optString("studyPhase") == "quiz" && deck != null && deck.length() > 0) {
        var idx = round.optInt("deckIndex", -1) + 1
        while (idx < deck.length()) {
            val candidate = deck.optJSONObject(idx)
            val cid = candidate?.optString("id").orEmpty()
            if (cid.isNotEmpty() && store.questionExists(cid)) {
                round.put("deckIndex", idx)
                present(candidate!!)
                return
            }
            idx++
        }
    }

    // ST-601: Ở giai đoạn luyện thêm, ưu tiên lấy câu hỏi hợp lệ từ extra_queue do phụ huynh thêm đích danh, tự động dọn bỏ các mục không còn hiệu lực đã bị xóa hoặc tạm dừng
    var queuedQuestion: JSONObject? = null
    if (extraStage) {
        val queueIds = store.extraQueue()
        if (queueIds.isNotEmpty()) {
            val fetched = HashMap<String, JSONObject>()
            val (pickedId, staleIds) = LearningEngine.selectNextExtraQueueId(queueIds, last) { qid ->
                val found = store.questionById(qid, enabledOnly = true)
                if (found != null) fetched[qid] = found
                found != null
            }
            for (stale in staleIds) store.popExtraQueue(stale)
            if (pickedId != null) queuedQuestion = fetched[pickedId]
        }
    }

    fun query(exclude: String?, onlyWrong: Boolean = false, missedOnly: Boolean = false): JSONObject? =
        store.pickQuestion(
            subjects = subjects, levels = levels, selectedLevel = selectedLevel, banks = banks,
            spaced = spaced, spacedWrongOnly = spacedWrongOnly,
            wrongFirst = wrongFirst, coverageFirst = coverageFirst, newFirst = newFirst,
            excludeId = exclude, onlyWrong = onlyWrong, missedOnly = missedOnly,
            gradeSubjects = gradeSubjects, explicitSubjectFilter = hasExplicitSubject
        )

    val question = queuedQuestion ?: when {
        focus == "wrong" -> query(last, onlyWrong = true) ?: query(null, onlyWrong = true)
            ?: query(last) ?: query(null)
        focus == "due" && spacedWrongOnly -> query(last, missedOnly = true) ?: query(null, missedOnly = true)
            ?: query(last) ?: query(null)
        wrongFirst && extraStage -> query(last, onlyWrong = true)
            ?: (if (spaced && spacedWrongOnly) query(last, missedOnly = true) else null)
            ?: query(last) ?: query(null)
        else -> query(last) ?: query(null)
    } ?: throw IllegalArgumentException(
        if (subjects.isNotEmpty() || levels.isNotEmpty() || banks.isNotEmpty() || gradeSubjects.isNotEmpty())
            "Phạm vi làm bài hiện tại không có câu hỏi nào, vui lòng kiểm tra môn học / khối lớp của bộ đề hoặc điều chỉnh phạm vi"
        else "Bộ đề trống, vui lòng nhờ phụ huynh thêm câu hỏi"
    )

    present(question)
}

internal fun LearningEngine.buildStudyCards(deck: JSONArray, ratedIds: Set<String>): JSONArray {
    val cards = JSONArray()
    for (i in 0 until deck.length()) {
        val item = deck.optJSONObject(i) ?: continue
        val qid = item.optString("id")
        val card = JSONObject()
            .put("id", qid)
            .put("q", item.optString("q"))
            .put("type", item.optString("type", "single"))
            .put("a", item.optJSONArray("a") ?: JSONArray())
            .put("tip", item.optString("tip"))
            .put("language", item.optString("language", ""))
            .put("image", item.optString("image"))
            .put("audio", item.optString("audio"))
            .put("subject", item.optString("subject"))
            .put("level", item.optString("level"))
            .put("answerDisplay", LearningEngine.formatAnswerDisplay(item))
            .put("intervals", store.previewIntervals(qid))
            .put("rated", qid in ratedIds)
        item.optJSONArray("optionImages")?.let { card.put("optionImages", it) }
        item.optJSONArray("images")?.let { card.put("images", it) }
        cards.put(card)
    }
    return cards
}

internal fun LearningEngine.publicRound(round: JSONObject): JSONObject {
    val copy = JSONObject(round.toString())
    copy.optJSONObject("question")?.let { question ->
        LearningEngine.SECRET_QUESTION_FIELDS.forEach { question.remove(it) }
    }
    if (copy.optString("studyPhase") == "memorize") {
        val deck = round.optJSONArray("studyDeck") ?: JSONArray()
        val ratedArr = round.optJSONArray("ratedIds") ?: JSONArray()
        val ratedSet = (0 until ratedArr.length()).map { ratedArr.optString(it) }.toSet()
        copy.put("studyCards", buildStudyCards(deck, ratedSet))
    }
    copy.remove("studyDeck")
    copy.remove("rules")
    copy.remove("presentedIds")
    return copy.put("extraPool", number("extra_pool")).put("status", status()).put("study", store.studySummary())
}

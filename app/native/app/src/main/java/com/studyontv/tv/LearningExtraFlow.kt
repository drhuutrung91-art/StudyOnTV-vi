package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.min

/** Giai đoạn chính của vòng này đã đạt chuẩn hay chưa (nguồn chân lý duy nhất cho nextQuestion và answer). */
internal fun isBaseDoneImpl(round: JSONObject): Boolean {
    val target = round.optInt("target")
    return when (round.optString("mode")) {
        "streak" -> round.optInt("streak") >= target
        "count" -> round.optInt("correct") >= target
        else -> round.optInt("answered") >= target
    }
}

/** Có đang ở vòng tự học/không kiểm soát hay không (chế độ chỉ luyện đề, khung giờ tự do hoặc lượt học do người dùng chủ động mở). */
internal fun isVoluntaryImpl(round: JSONObject, supervisionEnabled: Boolean): Boolean =
    round.optBoolean("voluntary") || !supervisionEnabled

/** Vòng hiện tại có bật cơ chế luyện thêm câu sai hay không. */
internal fun isExtraEnabledImpl(round: JSONObject, supervisionEnabled: Boolean): Boolean {
    if (isVoluntaryImpl(round, supervisionEnabled)) return false
    if (round.optString("mode") == "count") return false
    return round.optJSONObject("rules")?.optBoolean("extraEnabled", true) ?: true
}

/** Hiện tại có nên bước vào giai đoạn ra đề luyện thêm câu sai hay không (ràng buộc thống nhất extraEnabled, extraPool và baseDone). */
internal fun isExtraStageImpl(round: JSONObject, extraPool: Long, supervisionEnabled: Boolean): Boolean {
    if (!isExtraEnabledImpl(round, supervisionEnabled) || extraPool <= 0L) return false
    return round.optString("mode") == "practice" || isBaseDoneImpl(round)
}

/** Chọn ID câu hỏi hợp lệ tiếp theo từ hàng đợi luyện thêm đích danh, đồng thời thu thập các ID không còn hiệu lực (đã xóa hoặc tạm dừng) để dọn dẹp. */
internal fun selectNextExtraQueueIdImpl(
    queueIds: List<String>,
    lastId: String?,
    isValid: (String) -> Boolean
): Pair<String?, List<String>> {
    val stale = mutableListOf<String>()
    var fallback: String? = null
    for (qid in queueIds) {
        if (!isValid(qid)) {
            stale.add(qid)
            continue
        }
        if (qid != lastId) return qid to stale
        if (fallback == null) fallback = qid
    }
    return fallback to stale
}

internal fun planClearExtraActiveRoundImpl(
    round: JSONObject?,
    supervisionEnabled: Boolean
): LearningEngine.Companion.ClearExtraRoundAction {
    if (round == null || round.has("pendingReview")) return LearningEngine.Companion.ClearExtraRoundAction.NONE
    val mode = round.optString("mode")
    if (mode == "practice") {
        return if (round.optBoolean("extra")) LearningEngine.Companion.ClearExtraRoundAction.CLEAR_EXTRA_FLAG
        else LearningEngine.Companion.ClearExtraRoundAction.NONE
    }
    if (!isBaseDoneImpl(round)) {
        return if (round.optBoolean("extra")) LearningEngine.Companion.ClearExtraRoundAction.CLEAR_EXTRA_FLAG
        else LearningEngine.Companion.ClearExtraRoundAction.NONE
    }
    val rules = round.optJSONObject("rules")
    val passRatio = rules?.optDouble("passRatio", 0.6) ?: 0.6
    val passed = mode in listOf("streak", "count") ||
        round.optInt("correct") >= ceil(round.optInt("target") * passRatio).toInt()
    return if (passed) LearningEngine.Companion.ClearExtraRoundAction.SETTLE_PASS
    else LearningEngine.Companion.ClearExtraRoundAction.SETTLE_FAIL
}

/** ST-601: Lọc trùng và đưa các câu hỏi hợp lệ được chọn từ sổ câu sai vào hàng đợi luyện thêm đích danh, đồng thời tăng bộ đếm kho luyện thêm. */
internal fun LearningEngine.addWrongToExtraPoolImpl(ids: List<String>): JSONObject {
    day()
    val db = store.writableDatabase
    var added = 0
    var nextPool = 0L
    var queue: List<String> = emptyList()
    db.beginTransaction()
    try {
        added = store.addToExtraQueue(ids)
        queue = store.extraQueue()
        val currentPool = number("extra_pool")
        nextPool = maxOf(currentPool + added.toLong(), queue.size.toLong())
        put("extra_pool", nextPool)
        if (added > 0) {
            store.logEvent("extra_added", JSONObject().put("count", added).put("source", "wrong_book"))
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
        publishNavigation()
    }
    return JSONObject()
        .put("ok", true)
        .put("added", added)
        .put("extraPool", nextPool)
        .put("extraQueueIds", JSONArray(queue))
        .put("learning", status())
}

/** ST-602: Xóa nguyên tử kho luyện thêm, tiến độ tích lũy câu sai và hàng đợi luyện thêm đích danh; nếu vòng hiện tại đang ở giai đoạn luyện thêm thì thu gọn ổn thỏa không để bị treo. */
internal fun LearningEngine.clearExtraPoolImpl(): JSONObject {
    day()
    val db = store.writableDatabase
    var cleared = 0L
    db.beginTransaction()
    try {
        cleared = number("extra_pool")
        put("extra_pool", 0)
        put("wrong_progress", 0)
        store.clearExtraQueue()

        val round = active()
        val config = store.config()
        val supervisionEnabled = config.optBoolean("supervisionEnabled", true)
        when (LearningEngine.planClearExtraActiveRound(round, supervisionEnabled)) {
            LearningEngine.Companion.ClearExtraRoundAction.SETTLE_PASS,
            LearningEngine.Companion.ClearExtraRoundAction.SETTLE_FAIL -> {
                val r = round!!
                val passed = LearningEngine.planClearExtraActiveRound(r, supervisionEnabled) ==
                    LearningEngine.Companion.ClearExtraRoundAction.SETTLE_PASS
                val voluntary = LearningEngine.isVoluntary(r, supervisionEnabled)
                val rules = r.optJSONObject("rules") ?: config
                var grant = 0L
                if (passed && !voluntary) {
                    val requested = if (rules.optBoolean("difficultyRewardEnabled")) r.optLong("earnedMs")
                    else rules.optLong("sessionMinutes", 10) * 60000L
                    val budget = time.dailyLimit(limitConfig(config)) - number("used_ms") - number("credit_ms") - freeBalance()
                    grant = min(requested, budget.coerceAtLeast(0))
                    put("credit_ms", number("credit_ms") + grant)
                    store.logEvent("quiz_pass", JSONObject().put("roundId", r.optString("id")).put("minutes", grant / 60000.0))
                }
                store.logEvent("quiz", JSONObject().put("native", true).put("voluntary", voluntary)
                    .put("total", r.optInt("answered")).put("correct", r.optInt("correct")).put("passed", passed))
                store.set("active_round", "")
                put("quiz_generation", number("quiz_generation") + 1)
            }
            LearningEngine.Companion.ClearExtraRoundAction.CLEAR_EXTRA_FLAG -> {
                val r = round!!
                r.put("extra", false)
                store.set("active_round", r.toString())
                put("quiz_generation", number("quiz_generation") + 1)
            }
            LearningEngine.Companion.ClearExtraRoundAction.NONE -> Unit
        }

        store.logEvent("extra_pool_cleared", JSONObject().put("cleared", cleared))
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
        publishNavigation()
    }
    return JSONObject()
        .put("ok", true)
        .put("cleared", cleared)
        .put("extraPool", 0)
        .put("learning", status())
}

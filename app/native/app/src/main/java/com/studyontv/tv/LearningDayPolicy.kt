package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONObject
import kotlin.math.min

/**
 * Lập lịch trừ thời gian bằng hàm thuần túy: trừ liền mạch theo thứ tự free_quota_ms -> boot_quota_ms -> credit_ms,
 * khi hạn mức miễn phí hết thì trừ tiếp phần dư sang credit_ms, không làm mất phần lẻ.
 */
internal fun planUsageDeductionImpl(
    requestedMs: Long,
    availableMs: Long,
    freeQuotaMs: Long,
    bootQuotaMs: Long,
    creditMs: Long,
    maxSingleMs: Long
): LearningEngine.Companion.UsageDeduction {
    var left = min(requestedMs.coerceIn(0L, maxSingleMs.coerceAtLeast(0L)), availableMs.coerceAtLeast(0L))
    val freeConsumed = min(left, freeQuotaMs.coerceAtLeast(0L))
    left -= freeConsumed
    val bootConsumed = min(left, bootQuotaMs.coerceAtLeast(0L))
    left -= bootConsumed
    val creditConsumed = min(left, creditMs.coerceAtLeast(0L))
    return LearningEngine.Companion.UsageDeduction(freeConsumed, bootConsumed, creditConsumed)
}

internal fun hasUsableWatchQuotaImpl(remainingMs: Long, freeQuotaMs: Long): Boolean =
    (remainingMs / 1000L) > 0L || (freeQuotaMs / 1000L) > 0L

internal fun computeCanExitImpl(
    supervision: Boolean,
    reason: String,
    remainingMs: Long,
    freeQuotaMs: Long,
    free: Boolean
): Boolean = !supervision || (reason.isEmpty() && (free || hasUsableWatchQuotaImpl(remainingMs, freeQuotaMs)))

/** Hạn mức còn có thể trừ hôm nay: giới hạn mỗi ngày - đã dùng, và không được vượt quá hạn mức "cho tới lúc phải nghỉ". */
internal fun LearningEngine.capacity(config: JSONObject): Long {
    if (time.left("feedback_deadline") > 0) return 0
    return minOf(
        (time.dailyLimit(limitConfig(config)) - number("used_ms")).coerceAtLeast(0),
        time.beforeRest(config)
    )
}

internal fun LearningEngine.freeBalance(): Long = number("free_quota_ms") + number("boot_quota_ms")

internal fun LearningEngine.usableFree(config: JSONObject): Long = min(freeBalance(), capacity(config))

internal fun LearningEngine.usableCredit(config: JSONObject): Long =
    min(number("credit_ms"), (capacity(config) - usableFree(config)).coerceAtLeast(0))

internal fun LearningEngine.day() {
    val db = store.writableDatabase
    // Xác định ngày tính mức sử dụng trước khi mở transaction quyết toán; status() bên trong transaction không được chuyển ngày lại.
    if (db.inTransaction()) return
    val clock = store.clockReading()
    val current = usageDayStart(clock.millis)
    val previousUsageDay = store.get("usage_day").toLongOrNull()
    val previousSource = store.get("usage_day_source")
    val rejectedSystemDay = store.get("usage_day_rejected_system").toLongOrNull()
    val networkTime = clock.source == DeviceClock.Source.NETWORK
    // Khi đồng hồ lùi về giờ hệ thống một lần nữa, ngày tương lai đã được hiệu chỉnh không được kích hoạt chuyển ngày thêm lần nào nữa.
    val rejectedFallback = !networkTime && rejectedSystemDay != null && current >= rejectedSystemDay

    // Ngày ghi sổ của phiên bản cũ không có nguồn cũng có thể đến từ giờ hệ thống sai. Khi hiệu chỉnh ngày vẫn dùng tiếp sổ cái hiện tại, không cấp lại hạn mức.
    if (networkTime && previousUsageDay != null && current < previousUsageDay &&
        previousSource != DeviceClock.Source.NETWORK.id) {
        db.beginTransaction()
        try {
            put("usage_day_rounds", store.roundsDoneToday().toLong())
            put("usage_day", current)
            store.set("usage_day_source", clock.source.id)
            put("usage_day_rejected_system", minOf(previousUsageDay, rejectedSystemDay ?: previousUsageDay))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        Diag.warn("Day", "Thời gian mạng đã hiệu chỉnh ngày ghi sổ tương lai, giữ nguyên hạn mức previous=$previousUsageDay current=$current")
    } else if (previousUsageDay == null || (current > previousUsageDay && !rejectedFallback)) {
        db.beginTransaction()
        try {
            if (pendingUsageMs > 0) store.logEvent("usage", JSONObject().put("milliseconds", pendingUsageMs))
            val rounds = if (previousUsageDay == null) store.roundsInDay(current) else 0
            put("usage_day", current)
            put("usage_day_rounds", rounds.toLong())
            store.set("usage_day_source", clock.source.id)
            if (networkTime && rejectedSystemDay != null && current >= rejectedSystemDay) {
                store.set("usage_day_rejected_system", "")
            }
            put("credit_ms", 0)
            put("used_ms", 0)
            put("cap_adjust_ms", 0)
            store.set("video_lesson", "")
            if (time.left("rest_deadline") == 0L) put("rest_watched_ms", 0)
            val freeMin = store.config().optLong("dailyFreeMinutes", 0L)
            put("free_quota_ms", freeMin * 60000L)
            put("free_used_ms", 0)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        pendingUsageMs = 0
        return
    } else {
        // Một số thiết bị khi khởi động nguội sẽ dùng ngày xuất xưởng rồi mới khôi phục sau khi đồng bộ giờ. Khi đồng hồ lùi lại, giữ nguyên ngày sử dụng và số dư ban đầu.
        if (current < previousUsageDay && lastLoggedRollbackDay != previousUsageDay) {
            lastLoggedRollbackDay = previousUsageDay
            Diag.warn("Day", "Phát hiện ngày bị lùi lại, giữ nguyên ngày ghi sổ và hạn mức previous=$previousUsageDay current=$current")
        }
        if (networkTime && current == previousUsageDay && previousSource != clock.source.id) {
            store.set("usage_day_source", clock.source.id)
        }
    }
    if (store.get("free_used_ms").isEmpty()) {
        // Nâng cấp từ bản cũ: chưa có free_used_ms thì ước lượng hạn mức miễn phí đã dùng từ thời lượng đã dùng trong ngày.
        val daily = store.config().optLong("dailyFreeMinutes", 0L) * 60000L
        put("free_used_ms", min(number("used_ms"), daily).coerceAtLeast(0))
    }
}

internal fun LearningEngine.saveConfigImpl(input: JSONObject): JSONObject {
    day()
    val previousDaily = store.config().optLong("dailyFreeMinutes") * 60000L
    val previousFree = number("free_quota_ms")
    val usedFree = number("free_used_ms")
    val db = store.writableDatabase
    db.beginTransaction()
    try {
        val config = store.saveConfig(input)
        val daily = config.optLong("dailyFreeMinutes") * 60000L
        val granted = (previousFree + (daily - previousDaily)).coerceAtLeast(0)
        val cap = (daily - usedFree).coerceAtLeast(0)
        put("free_quota_ms", min(granted, cap))
        db.setTransactionSuccessful()
        return config
    } finally { db.endTransaction(); publishNavigation() }
}

/** Ở chế độ chỉ luyện đề và ghi nhớ (supervisionEnabled=false), không bật khóa màn hình theo thời lượng, ưu tiên cho qua trước mọi quy tắc kiểm soát. */
internal fun LearningEngine.freeNow(c: JSONObject, point: ScheduleWindow? = activeWindow(c)): Boolean {
    if (!c.optBoolean("supervisionEnabled", true)) return true
    val o = override()
    if (o != null) return o.optString("mode") in listOf("unlock", "indefinite")
    if (inBedtime(c)) return false
    if (point != null) return point.mode != "counted"
    return scheduleFree(c)
}

internal fun LearningEngine.statusImpl(): JSONObject {
    day()
    val inTransaction = store.writableDatabase.inTransaction()
    val c = store.config()
    val supervision = c.optBoolean("supervisionEnabled", true)
    val remaining = usableCredit(c)
    val used = number("used_ms")
    val rounds = store.roundsDoneToday()
    val o = if (supervision) override() else null
    val point = if (supervision) activeWindow(c) else null
    val limit = if (point?.mode == "counted") JSONObject(c.toString()).put("dailyMinutes", point.dailyMinutes) else c
    val free = freeNow(c, point)
    val freeQuota = usableFree(c)
    val rest = if (supervision) time.restLeft(c) else 0L
    val hold = time.left("feedback_deadline")
    val reason = when {
        !supervision -> if (hold > 0) "feedback" else ""
        o?.optString("mode") == "lock" -> "locked"
        free -> ""
        rest > 0 -> "rest"
        hold > 0 -> "feedback"
        inBedtime(c) -> "bedtime"
        used >= time.dailyLimit(limit) -> "quota"
        c.optString("scheduleMode", "allow") != "control" && !inWindow(c) -> "schedule"
        freeQuota > 0 -> ""
        c.optBoolean("roundsLimitEnabled", true) && rounds >= c.getInt("roundsPerDay") && remaining <= 0 -> "rounds"
        c.optBoolean("roundsLimitEnabled", true) && rounds >= c.getInt("roundsPerDay") -> ""
        remaining > 0 -> ""
        else -> "timeup"
    }
    val nextAt = if (reason == "locked") o?.optLong("until") ?: 0L
        else if (reason == "bedtime") nextBedtimeEnd(c)
        else if (reason in listOf("quota", "rounds", "schedule")) nextAvailable(c, reason != "schedule") else 0L
    // Thời lượng miễn phí mỗi ngày, miễn phí khi khởi động và thời lượng thưởng đều cho phép dùng phím Quay lại và phím Home.
    val canExit = LearningEngine.computeCanExit(supervision, reason, remaining, freeQuota, free)
    val activeRound = active()
    val heldFeedback = try { JSONObject(store.get("feedback_result").ifEmpty { "{}" }) } catch (_: Exception) { JSONObject() }
    val heldResult = heldFeedback.optJSONObject("result")
    val heldReviewId = heldResult?.optString("reviewId").orEmpty()
    val result = JSONObject().put("remainingSeconds", remaining / 1000).put("usedMinutes", used / 60000.0)
        .put("supervisionEnabled", supervision)
        .put("quizGeneration", number("quiz_generation"))
        .put("activeRoundId", activeRound?.optString("id").orEmpty())
        .put("activeNonce", activeRound?.optString("nonce").orEmpty())
        .put("extraPool", number("extra_pool")).put("wrongProgress", number("wrong_progress"))
        .put("nextAvailableAt", nextAt).put("nextAtText", if (nextAt > 0) DeviceClock.format(nextAt, store) else "").put("free", free)
        .put("restSeconds", (rest + 999) / 1000).put("feedbackSeconds", (hold + 999) / 1000)
        .put("todayLimitMinutes", if (supervision && c.optBoolean("dailyLimitEnabled", true)) time.dailyLimit(limit) / 60000.0 else JSONObject.NULL)
        .put("bootFreeSeconds", min(number("boot_quota_ms"), freeQuota) / 1000)
        .put("freeQuotaSeconds", freeQuota / 1000)
        .put("roundsDoneToday", rounds).put("reason", reason).put("override", o ?: JSONObject.NULL).put("awaitingReview", activeRound?.has("pendingReview") == true)
        .put("autoFeedbackPending", heldResult?.optBoolean("wrongAnswerNext") == true && heldFeedback.optJSONObject("question") != null &&
            (heldReviewId.isEmpty() || heldReviewId == store.get("review_feedback")))
        .put("activePoint", point?.let { JSONObject().put("name", it.name).put("mode", it.mode).put("until", it.until) } ?: JSONObject.NULL)
        .put("canExit", canExit)
        .put("scheduleText", scheduleText(c))
    // status bên trong transaction không được để lộ sớm trạng thái thưởng hoặc mở khóa chưa commit ra bên ngoài
    if (!inTransaction)
        updateExitSnapshot(LearningExitSnapshot(canExit, SystemClock.elapsedRealtime()))
    return result
}

internal fun LearningEngine.consumeImpl(milliseconds: Long) {
    try { consumeUsage(milliseconds) } finally { publishNavigation() }
}

internal fun LearningEngine.consumeAndStatusImpl(milliseconds: Long): JSONObject {
    try {
        consumeUsage(milliseconds)
    } catch (e: Exception) {
        publishNavigation()
        throw e
    }
    return status()
}

internal fun LearningEngine.consumeUsage(milliseconds: Long) {
    day()
    val config = store.config()
    if (!config.optBoolean("supervisionEnabled", true)) { flushUsage(); return }
    if (time.restLeft(config) > 0 || time.left("feedback_deadline") > 0) { flushUsage(); return }
    if (freeNow(config)) { flushUsage(); return }
    if (inBedtime(config)) { flushUsage(); return }
    if (config.optString("scheduleMode", "allow") != "control" && !inWindow(config)) { flushUsage(); return }
    val freeQuotaNow = number("free_quota_ms")
    val bootQuotaNow = number("boot_quota_ms")
    val creditNow = number("credit_ms")
    val plan = LearningEngine.planUsageDeduction(
        requestedMs = milliseconds,
        availableMs = capacity(config),
        freeQuotaMs = freeQuotaNow,
        bootQuotaMs = bootQuotaNow,
        creditMs = creditNow
    )
    if (plan.totalConsumed <= 0L) { flushUsage(); return }
    val db = store.writableDatabase
    db.beginTransaction()
    try {
        if (plan.freeQuotaConsumed > 0L) {
            put("free_quota_ms", (freeQuotaNow - plan.freeQuotaConsumed).coerceAtLeast(0L))
            put("free_used_ms", number("free_used_ms") + plan.freeQuotaConsumed)
        }
        if (plan.bootQuotaConsumed > 0L) {
            put("boot_quota_ms", (bootQuotaNow - plan.bootQuotaConsumed).coerceAtLeast(0L))
        }
        if (plan.creditConsumed > 0L) {
            put("credit_ms", (creditNow - plan.creditConsumed).coerceAtLeast(0L))
        }
        put("used_ms", number("used_ms") + plan.totalConsumed)
        pendingUsageMs += plan.totalConsumed
        time.consumed(config, plan.totalConsumed)
        val quotaExhausted = (plan.freeQuotaConsumed > 0L && freeQuotaNow <= plan.freeQuotaConsumed) ||
            (plan.bootQuotaConsumed > 0L && bootQuotaNow <= plan.bootQuotaConsumed) ||
            (plan.creditConsumed > 0L && creditNow <= plan.creditConsumed)
        if (pendingUsageMs >= 30_000L || quotaExhausted) flushUsage()
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

internal fun LearningEngine.consumeRecoveredImpl(milliseconds: Long) {
    try {
        var left = milliseconds.coerceAtLeast(0L)
        while (left > 0L) {
            val chunk = minOf(left, LearningEngine.MAX_SINGLE_CONSUME_MS)
            consumeUsage(chunk)
            left -= chunk
        }
    } finally {
        publishNavigation()
    }
}

internal fun LearningEngine.flushUsageImpl() {
    if (pendingUsageMs <= 0) return
    store.logEvent("usage", JSONObject().put("milliseconds", pendingUsageMs))
    pendingUsageMs = 0
}

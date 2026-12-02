package com.studyontv.tv

import org.json.JSONObject

/** Mức chênh lệch tạm ngừng CPU tối thiểu để xác định chế độ ngủ sâu (STR) trên TV đã có hiệu lực: khi sáng màn hình nhân hệ điều hành giữ wake lock nên hiệu số này gần bằng 0 */
internal const val TV_DEEP_SLEEP_THRESHOLD_MS = 2_000L

/**
 * Tính số mili-giây còn lại của mở khóa tạm thời / khóa tạm thời có hẹn giờ:
 * Chỉ dùng đồng hồ đơn điệu khi thiết bị cung cấp boot_count đáng tin cậy (>= 0) và đồng hồ đơn điệu không bị lùi lại,
 * tránh việc trên Android 5/6 (boot_count luôn là -1) sau khi khởi động lại elapsedRealtime về 0 khiến trạng thái mở khóa còn sót sang ngày hôm sau.
 */
internal fun computeRemoteOverrideLeftMs(
    record: JSONObject,
    currentBoot: Int,
    elapsed: Long,
    nowWall: Long
): Long {
    val sameBoot = TimePolicy.isSameBoot(record, currentBoot, elapsed) && record.optLong("untilElapsed") > 0L
    return if (sameBoot) record.optLong("untilElapsed") - elapsed else record.optLong("until") - nowWall
}

/**
 * Kiểm tra mở khóa tạm thời "đến lần tắt máy này (untilShutdown)" đã hết hiệu lực hay chưa:
 * - Mọi thiết bị: mode bất thường, boot_count không khả dụng hoặc thay đổi, đồng hồ đơn điệu lùi lại (tắt máy thật / mất điện / khởi động lại) đều mất hiệu lực;
 * - Phía TV (standbyEnds=true): ngoài ra sau khi trải qua chế độ chờ tắt màn hình (sleepSeq thay đổi) hoặc ngủ sâu STR
 *   (mức tăng elapsedRealtime - uptimeMillis >= 2s) cũng mất hiệu lực, tương thích với thao tác tắt máy giả bằng điều khiển từ xa trên smart TV;
 * - Điện thoại/máy tính bảng (standbyEnds=false): chờ, khóa màn hình, tắt màn hình không mất hiệu lực, tránh bấm nhầm khóa màn hình làm mất mở khóa tạm thời.
 */
internal fun isUntilShutdownExpired(
    record: JSONObject,
    currentBoot: Int,
    elapsed: Long,
    currentSleepSeq: Long,
    currentDeepSleepMs: Long
): Boolean {
    val mode = record.optString("mode")
    if (mode != "unlock" || currentBoot < 0 || record.optInt("boot", -1) != currentBoot ||
        record.optLong("atElapsed", -1L) !in 0..elapsed) {
        return true
    }
    if (record.optBoolean("standbyEnds", false)) {
        if (record.has("sleepSeq") && record.optLong("sleepSeq", -1L) != currentSleepSeq) return true
        if (record.has("atDeepSleepMs")) {
            val baseSleep = record.optLong("atDeepSleepMs", 0L)
            if (currentDeepSleepMs - baseSleep >= TV_DEEP_SLEEP_THRESHOLD_MS) return true
        }
    }
    return false
}

internal fun LearningEngine.currentSleepSeq(): Long =
    store.get("tv_sleep_seq", "0").toLongOrNull() ?: 0L

internal fun LearningEngine.currentDeepSleepMs(elapsed: Long = elapsedRealtime()): Long =
    (elapsed - uptimeMillis()).coerceAtLeast(0L)

/**
 * Ghi nhận chuyển đổi sáng màn hình / tắt màn hình ở mức thiết bị:
 * Chỉ tăng tv_sleep_seq khi chuyển từ sáng màn hình (hoặc trạng thái chưa rõ) sang tắt màn hình, tránh việc service khởi động lại nhiều lần trong lúc tắt màn hình làm tăng lặp lại
 * gây xóa nhầm bản ghi mở khóa mới "do phụ huynh mở khóa từ xa trong lúc tắt màn hình".
 */
internal fun LearningEngine.recordAwakeTransition(awake: Boolean) {
    if (!awake) {
        if (store.get("tv_last_awake") != "0") {
            store.set("tv_last_awake", "0")
            store.set("tv_sleep_seq", (currentSleepSeq() + 1L).toString())
        }
    } else if (store.get("tv_last_awake") != "1") {
        store.set("tv_last_awake", "1")
    }
}

/** Khi nhận broadcast khởi động nhanh hoặc sáng màn hình lại sau khi tắt ngoại tuyến thì tăng thẳng thế hệ chờ, dự phòng trường hợp tiến trình không còn sống trong lúc tắt màn hình */
internal fun LearningEngine.recordStandbyTransition() {
    store.set("tv_sleep_seq", (currentSleepSeq() + 1L).toString())
}

internal fun LearningEngine.overrideImpl(): JSONObject? {
    val raw = store.get("remote_override").takeIf { it.isNotEmpty() } ?: return null
    val o = try { JSONObject(raw) } catch (_: Exception) { store.set("remote_override", ""); return null }
    val until = o.optLong("until")
    val mode = o.optString("mode")
    val elapsed = elapsedRealtime()
    // Lưu bền vững đến lần tắt máy này: không mất hiệu lực khi ứng dụng khởi tạo lại; tự động khôi phục quy tắc sau khi mất điện/khởi động lại hoặc tắt màn hình chờ/tắt máy giả STR bằng điều khiển TV.
    if (o.optBoolean("untilShutdown")) {
        val boot = store.bootCount()
        if (isUntilShutdownExpired(o, boot, elapsed, currentSleepSeq(), currentDeepSleepMs(elapsed))) {
            store.set("remote_override", "")
            store.logEvent("remote", JSONObject().put("action", "expired").put("mode", mode).put("untilShutdown", true))
            return null
        }
        return o.put("remainingSeconds", -1)
    }
    if (mode == "indefinite") return o.put("remainingSeconds", -1)
    if (until == 0L) return o.put("remainingSeconds", -1)
    val left = computeRemoteOverrideLeftMs(o, store.bootCount(), elapsed, System.currentTimeMillis())
    if (left <= 0) {
        store.set("remote_override", "")
        store.logEvent("remote", JSONObject().put("action", "expired").put("mode", o.optString("mode")))
        return null
    }
    return o.put("remainingSeconds", (left + 999) / 1000)
}

internal fun LearningEngine.remoteImpl(action: String, minutes: Int, source: String, untilShutdown: Boolean): JSONObject {
    require(!untilShutdown || action == "unlock") { "Chỉ mở khóa tạm thời mới hỗ trợ đến lần tắt máy này" }
    require(!untilShutdown || minutes == 0) { "Chế độ đến lần tắt máy này không thể chỉ định thêm số phút mở khóa" }
    when (action) {
        "credit" -> { day(); time.adjust(minutes, store.config()) }
        "cancel" -> store.set("remote_override", "")
        "indefinite" -> {
            store.set("remote_override", JSONObject().put("mode", "indefinite").put("minutes", 0)
                .put("at", System.currentTimeMillis()).put("source", source).put("boot", store.bootCount())
                .put("until", 0L).put("untilElapsed", 0L).toString())
        }
        "unlock", "lock" -> {
            require(action == "lock" || untilShutdown || minutes in 1..24 * 60) { "Thời lượng mở khóa cần từ 1 phút đến 24 giờ" }
            require(minutes in 0..7 * 24 * 60) { "Thời lượng khóa không hợp lệ" }
            val boot = store.bootCount()
            require(!untilShutdown || boot >= 0) { "Thiết bị hiện tại không thể nhận diện chính xác trạng thái bật máy, vui lòng dùng mở khóa hẹn giờ" }
            val ms = minutes * 60000L
            val wall = System.currentTimeMillis()
            val elapsed = elapsedRealtime()
            val record = JSONObject().put("mode", action).put("minutes", minutes)
                .put("at", wall).put("source", source).put("boot", boot)
                .put("untilShutdown", untilShutdown).put("atElapsed", elapsed)
                // Ngăn bản cũ hiểu nhầm mở khóa cho lần bật máy này thành vô thời hạn.
                .put("until", if (untilShutdown) -1L else if (ms == 0L) 0L else wall + ms)
                .put("untilElapsed", if (untilShutdown) -1L else if (ms == 0L) 0L else elapsed + ms)
            if (untilShutdown) {
                record.put("standbyEnds", isTvDevice())
                    .put("sleepSeq", currentSleepSeq())
                    .put("atDeepSleepMs", currentDeepSleepMs(elapsed))
            }
            store.set("remote_override", record.toString())
        }
        "clear_extra" -> {
            val cleared = clearExtraPool().optLong("cleared", 0L)
            store.logEvent("remote", JSONObject().put("action", action).put("cleared", cleared).put("source", source))
            return status()
        }
        else -> throw IllegalArgumentException("Thao tác không xác định")
    }
    flushUsage()
    store.logEvent("remote", JSONObject().put("action", action).put("minutes", minutes).put("source", source).put("untilShutdown", untilShutdown))
    return status()
}

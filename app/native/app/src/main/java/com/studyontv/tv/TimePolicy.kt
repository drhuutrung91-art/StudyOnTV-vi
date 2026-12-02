package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONObject

/** Chính sách thời lượng chỉ lưu lượng xem thực tế; thời hạn dùng đồng hồ đơn điệu trong cùng lần khởi động, sau khi khởi động lại dùng thời hạn đã lưu bền vững. */
class TimePolicy(
    private val store: LocalStore,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val wallTime: () -> Long = System::currentTimeMillis,
    private val boot: () -> Int
) {
    private fun n(key: String) = store.get(key, "0").toLongOrNull() ?: 0L
    private fun put(key: String, value: Long) = store.set(key, value.toString())
    private fun sameBoot(record: JSONObject, bootId: Int, elapsed: Long): Boolean =
        isSameBoot(record, bootId, elapsed)

    fun dailyLimit(config: JSONObject): Long = if (!config.optBoolean("dailyLimitEnabled", true)) Long.MAX_VALUE / 4
        else (config.optLong("dailyMinutes", 40) * 60000L + n("cap_adjust_ms")).coerceAtLeast(0)
    fun left(key: String): Long = resolveLeft(
        raw = store.get(key),
        currentBoot = boot(),
        elapsed = elapsedRealtime(),
        nowWall = wallTime(),
        onCorrupted = {
            Diag.warn("TimePolicy", "invalid deadline JSON for key=$key, clearing corrupted value")
            store.set(key, "")
        }
    )
    fun deadline(key: String, milliseconds: Long) {
        val elapsed = elapsedRealtime()
        store.set(key, JSONObject().put("boot", boot()).put("atElapsed", elapsed)
            .put("untilElapsed", elapsed + milliseconds).put("until", wallTime() + milliseconds).toString())
    }
    /** Ngưỡng bắt buộc nghỉ ngơi: khi phụ huynh giảm giá trị này, lượng xem đã tích lũy có thể lập tức vượt ngưỡng mới */
    private fun restWatchMs(config: JSONObject): Long = config.optLong("restWatchMinutes", 40) * 60000

    fun restLeft(config: JSONObject): Long {
        if (!config.optBoolean("restEnabled")) {
            if (n("rest_watched_ms") != 0L) put("rest_watched_ms", 0)
            if (store.get("rest_deadline").isNotEmpty()) store.set("rest_deadline", "")
            return 0
        }
        val left = left("rest_deadline")
        if (left == 0L && store.get("rest_deadline").isNotEmpty()) { store.set("rest_deadline", ""); put("rest_watched_ms", 0) }
        return left
    }

    /**
     * Còn bao nhiêu mili-giây nữa thì đến lúc "phải nghỉ ngơi".
     *
     * Cách cài đặt cũ chỉ xét `rest_watched_ms >= restWatchMinutes` là trả về 0, còn việc "thực sự bắt đầu nghỉ" (ghi
     * rest_deadline) chỉ diễn ra trong [consumed]. Khi phụ huynh giảm restWatchMinutes, dữ liệu tồn qua ngày hoặc dữ liệu cũ
     * đều có thể tạo ra vùng chết mà rest_watched_ms đã chạm ngưỡng nhưng rest_deadline bị rỗng: `beforeRest()==0` và
     * `restLeft()==0` => [LearningEngine.consume] không trừ được dù chỉ 1 mili-giây, trong khi status() vì vẫn còn số dư nên
     * trả về `reason=""` (issue #17: hiển thị còn thời gian, mãi không giảm, đến giờ cũng không bật màn hình học).
     *
     * Nay đổi thành "đến ngưỡng là vào chế độ nghỉ ngay": ghi bù rest_deadline để `reason="rest"`, `restSeconds>0`,
     * đồng nhất với hiển thị trên bảng điều khiển; khi hết giờ nghỉ (restLeft()==0) thì đưa rest_watched_ms về 0 để có thể trừ thời gian trở lại.
     */
    fun beforeRest(config: JSONObject): Long {
        if (!config.optBoolean("restEnabled")) return Long.MAX_VALUE
        val watch = restWatchMs(config)
        if (watch <= 0) return Long.MAX_VALUE          // Ngưỡng không hợp lệ (0 / số âm) tương đương không nghỉ, không để lại vùng chết
        // Tiện tay dọn phiên nghỉ đã hết hạn (restLeft sẽ đặt lại rest_watched_ms về 0)
        if (restLeft(config) > 0) return 0
        val watched = n("rest_watched_ms")
        if (watched >= watch) {
            val restMs = config.optLong("restMinutes", 10) * 60000
            deadline("rest_deadline", restMs)
            if (restMs > 0) Diag.warn("Rest", "Đã xem ${watched / 60000} phút đạt ngưỡng ${watch / 60000} phút nhưng chưa có bản ghi nghỉ ngơi → bắt đầu nghỉ ngay (#17 tự phục hồi)")
            return 0
        }
        return watch - watched
    }
    fun consumed(config: JSONObject, milliseconds: Long) {
        if (!config.optBoolean("restEnabled") || milliseconds <= 0) return
        val watched = n("rest_watched_ms") + milliseconds
        put("rest_watched_ms", watched)
        if (watched >= restWatchMs(config) && left("rest_deadline") == 0L)
            deadline("rest_deadline", config.optLong("restMinutes", 10) * 60000)
    }
    private fun canGrantBootQuota(interval: Long, bootId: Int, elapsed: Long, now: Long): Boolean {
        if (interval == 0L) return true
        val raw = store.get("boot_free_last_grant")
        if (raw.isEmpty()) return true
        val last = try {
            JSONObject(raw)
        } catch (_: Exception) {
            Diag.warn("TimePolicy", "invalid boot_free_last_grant JSON, clearing corrupted value")
            store.set("boot_free_last_grant", "")
            return true
        }
        val sinceGrant = if (sameBoot(last, bootId, elapsed)) elapsed - last.optLong("atElapsed")
            else now - last.optLong("at")
        return sinceGrant >= interval
    }

    fun awake(config: JSONObject, awake: Boolean) {
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            val elapsed = elapsedRealtime()
            val bootId = boot()
            val wasAwake = store.get("boot_free_awake") == "1"
            val newBoot = store.get("boot_free_boot") != bootId.toString() || elapsed < n("boot_free_elapsed")
            if (awake && (newBoot || !wasAwake)) {
                val quota = config.optLong("bootFreeMinutes") * 60000
                val interval = config.optLong("bootFreeIntervalMinutes") * 60000
                val now = wallTime()
                if (quota == 0L) {
                    put("boot_quota_ms", 0)
                } else if (canGrantBootQuota(interval, bootId, elapsed, now)) {
                    put("boot_quota_ms", quota)
                    store.set("boot_free_last_grant", JSONObject()
                        .put("boot", bootId).put("atElapsed", elapsed).put("at", now).toString())
                }
                store.set("boot_free_boot", bootId.toString())
            }
            store.set("boot_free_awake", if (awake) "1" else "0")
            put("boot_free_elapsed", elapsed)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        /**
         * Kiểm tra bản ghi thời hạn có còn thuộc lần khởi động hiện tại hay không:
         * Android 5/6 không có BOOT_COUNT, `bootCount()` luôn trả về -1, tuyệt đối không được nhận nhầm `-1 == -1` là cùng một lần khởi động,
         * nếu không sau khi sập nguồn khởi động lại, elapsedRealtime về 0 sẽ khiến mở khóa tạm thời / bắt buộc nghỉ không hết hiệu lực qua ngày.
         */
        internal fun isSameBoot(record: JSONObject, currentBoot: Int, elapsed: Long): Boolean =
            currentBoot >= 0 && record.optInt("boot", -2) == currentBoot && elapsed >= record.optLong("atElapsed")

        /** Phân tích JSON thời hạn lưu bền vững và tính số mili-giây còn lại; dữ liệu hỏng trả về 0 và gọi callback dọn dẹp, tránh làm sập tick kiểm soát và API trạng thái (ST-107) */
        internal fun resolveLeft(
            raw: String,
            currentBoot: Int,
            elapsed: Long,
            nowWall: Long,
            onCorrupted: () -> Unit = {}
        ): Long {
            if (raw.isEmpty()) return 0L
            val deadline = try {
                JSONObject(raw)
            } catch (_: Exception) {
                onCorrupted()
                return 0L
            }
            val sameBoot = isSameBoot(deadline, currentBoot, elapsed)
            return (if (sameBoot) deadline.optLong("untilElapsed") - elapsed else deadline.optLong("until") - nowWall).coerceAtLeast(0L)
        }
    }
    fun adjust(minutes: Int, config: JSONObject) {
        require(minutes != 0 && minutes in -480..480) { "Thời lượng điều chỉnh phải từ -480 đến 480 phút và không được bằng 0" }
        val delta = minutes * 60000L
        if (delta > 0) put("credit_ms", (n("credit_ms") + delta).coerceAtMost(480 * 60000L))
        else {
            var remove = -delta
            for (key in listOf("credit_ms", "free_quota_ms", "boot_quota_ms")) {
                val take = minOf(remove, n(key)); put(key, n(key) - take); remove -= take
            }
        }
        val base = config.optLong("dailyMinutes", 40) * 60000
        put("cap_adjust_ms", (n("cap_adjust_ms") + delta).coerceIn(-base, 480 * 60000L))
    }
}

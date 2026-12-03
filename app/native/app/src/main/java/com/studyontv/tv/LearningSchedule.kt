package com.studyontv.tv

import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * Kiểm tra khớp khung giờ học trực tuyến / miễn trừ cho người lớn (Issue #112).
 *
 * Khác với `dayIndex()` bên trong [LearningEngine]: ở đây dùng **thứ thực tế trong tuần**, không quy đổi ngày lễ thành Chủ nhật,
 * vì "lớp học trực tuyến 19:00 thứ Tư" vào ngày lễ vẫn là thứ Tư; 0 = Thứ Hai ... 6 = Chủ Nhật.
 *
 * Thời gian chính xác đến phút, khoảng nửa đóng [start, end) (19:00-20:15 gồm 19:00 và 20:14, không gồm 20:15).
 * end < start biểu thị khung giờ qua nửa đêm (23:30-00:30), phần sau nửa đêm được tính vào lịch của **ngày hôm trước**.
 */
object TimePointsMath {
    private val pattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")

    /** "HH:mm" -> số phút thứ bao nhiêu trong ngày; sai định dạng trả về null. */
    fun minutes(value: String?): Int? {
        val text = value ?: return null
        if (!pattern.matches(text)) return null
        return text.substring(0, 2).toInt() * 60 + text.substring(3, 5).toInt()
    }

    fun label(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    /** [minute] có nằm trong [start, end) hay không; start == end được xem là khoảng trống. */
    fun inRange(start: Int, end: Int, minute: Int): Boolean = when {
        start == end -> false
        start < end -> minute >= start && minute < end
        else -> minute >= start || minute < end
    }

    /** Một ngày trong [days] tại thời điểm [minute] có khớp [start, end) hay không; khi qua nửa đêm phần kéo sang ngày hôm sau thuộc về ngày hôm trước. */
    fun hits(days: Set<Int>, start: Int, end: Int, day: Int, minute: Int): Boolean = when {
        start == end -> false
        start < end -> day in days && inRange(start, end, minute)
        else -> (day in days && minute >= start) || ((day + 6) % 7 in days && minute < end)
    }
}

/** Một khung giờ học trực tuyến hoặc khoảng miễn trừ cho người lớn đã khớp. */
internal class ScheduleWindow(
    val name: String,
    val days: Set<Int>,
    val start: Int,
    val end: Int,
    val mode: String,
    val dailyMinutes: Int,
    val until: String
)

/** Tìm khung nửa giờ mở tiếp theo trong cửa sổ 9 ngày; nếu lịch tuần cấm toàn bộ (không có bất kỳ ký tự '1' nào) thì trả về 0L, tránh báo nhầm thời điểm hiện tại hoặc 0 giờ ngày mai. */
internal fun findNextAvailableSlotMillisImpl(
    slots: List<String>,
    nowMs: Long,
    tomorrow: Boolean,
    timeZone: TimeZone,
    dayIndexOf: (Calendar) -> Int
): Long {
    val base = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMs
        if (tomorrow) {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        }
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    for (offset in 0..8) {
        val day = (base.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, offset)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val index = dayIndexOf(day)
        val daySlots = slots.getOrNull(index) ?: continue
        for (slot in 0 until minOf(48, daySlots.length)) {
            if (daySlots[slot] != '1') continue
            val candidate = (day.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, slot / 2); set(Calendar.MINUTE, (slot % 2) * 30)
            }.timeInMillis
            if (candidate > nowMs) return candidate
        }
    }
    return 0L
}

internal fun LearningEngine.windows(config: JSONObject, key: String, defaultMode: String): List<ScheduleWindow> {
    val raw = config.optJSONArray(key) ?: return emptyList()
    val out = ArrayList<ScheduleWindow>(raw.length())
    for (i in 0 until raw.length()) {
        val item = raw.optJSONObject(i) ?: continue
        val start = TimePointsMath.minutes(item.optString("start")) ?: continue
        val end = TimePointsMath.minutes(item.optString("end")) ?: continue
        if (start == end) continue
        val days = LinkedHashSet<Int>()
        item.optJSONArray("days")?.let { arr ->
            for (d in 0 until arr.length()) arr.optInt(d, -1).takeIf { it in 0..6 }?.let { days.add(it) }
        }
        if (days.isEmpty()) continue
        val mode = if (defaultMode == "exempt") "exempt" else if (item.optString("mode") == "counted") "counted" else "free"
        val minutes = item.optInt("dailyMinutes", 0)
        if (mode == "counted" && minutes !in 1..480) continue
        out.add(ScheduleWindow(item.optString("name").take(20), days, start, end, mode, if (mode == "counted") minutes else 0, TimePointsMath.label(end)))
    }
    return out
}

internal fun LearningEngine.resolveWindow(config: JSONObject, cal: Calendar): ScheduleWindow? {
    val day = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    for (w in windows(config, "exemptWindows", "exempt")) if (TimePointsMath.hits(w.days, w.start, w.end, day, minute)) return w
    for (w in windows(config, "timePoints", "free")) if (TimePointsMath.hits(w.days, w.start, w.end, day, minute)) return w
    return null
}

internal fun LearningEngine.activeWindow(config: JSONObject): ScheduleWindow? = resolveWindow(config, now())

internal fun LearningEngine.limitConfig(config: JSONObject): JSONObject {
    val point = activeWindow(config) ?: return config
    if (point.mode != "counted") return config
    return JSONObject(config.toString()).put("dailyMinutes", point.dailyMinutes)
}

internal fun LearningEngine.weekSlots(config: JSONObject): List<String>? {
    val raw = config.optJSONArray("weekSlots") ?: return null
    if (raw.length() != 7) return null
    val list = (0 until 7).map { raw.optString(it) }
    return list.takeIf { days -> days.all { it.length == 48 && it.all { ch -> ch == '0' || ch == '1' } } }
}

/** Thứ Hai = 0 ... Chủ Nhật = 6; ngày lễ có thể sắp xếp theo lịch Chủ Nhật */
internal fun LearningEngine.dayIndex(config: JSONObject, cal: Calendar): Int {
    if (config.optString("holidayMode", "sunday") == "sunday") {
        val holiday = try { HolidayService.isHoliday(DeviceRuntime.appContext, cal) } catch (_: Throwable) { false }
        if (holiday) return 6
    }
    return (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
}

internal fun LearningEngine.allowedAt(config: JSONObject, cal: Calendar): Boolean {
    if (config.optBoolean("allDay")) return true
    val slots = weekSlots(config) ?: return true
    val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    return slots[dayIndex(config, cal)].getOrNull(minute / 30) == '1'
}

internal fun LearningEngine.inBedtimeAt(config: JSONObject, cal: Calendar): Boolean {
    if (!config.optBoolean("bedtimeEnabled")) return false
    val start = TimePointsMath.minutes(config.optString("bedtimeStart", "21:00")) ?: return false
    val end = TimePointsMath.minutes(config.optString("bedtimeEnd", "06:00")) ?: return false
    val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    return TimePointsMath.inRange(start, end, minute)
}

internal fun LearningEngine.inBedtime(config: JSONObject): Boolean = inBedtimeAt(config, now())

internal fun LearningEngine.nextBedtimeEnd(config: JSONObject): Long {
    val current = now()
    val end = TimePointsMath.minutes(config.optString("bedtimeEnd", "06:00")) ?: return current.timeInMillis
    val next = (current.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, end / 60)
        set(Calendar.MINUTE, end % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    if (next.timeInMillis <= current.timeInMillis) next.add(Calendar.DAY_OF_YEAR, 1)
    if (!config.optBoolean("allDay")) {
        val slots = weekSlots(config)
        if (slots != null && !allowedAt(config, next)) {
            return LearningEngine.findNextAvailableSlotMillis(slots, next.timeInMillis - 1, false, current.timeZone) { dayIndex(config, it) }
        }
    }
    return next.timeInMillis
}

internal fun LearningEngine.inWindow(config: JSONObject): Boolean = allowedAt(config, now())

internal fun LearningEngine.scheduleText(config: JSONObject): String {
    if (config.optBoolean("allDay")) return "Khả dụng cả ngày"
    val slots = weekSlots(config) ?: return ""
    val labels = listOf("Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "CN")
    val parts = mutableListOf<String>()
    var start = 0
    while (start < 7) {
        var end = start
        while (end + 1 < 7 && slots[end + 1] == slots[start]) end++
        val label = when (end - start) {
            0 -> labels[start]
            1 -> labels[start] + ", " + labels[end]
            else -> labels[start] + "–" + labels[end]
        }
        val ranges = slotRanges(slots[start])
        parts += if (ranges.isEmpty()) "$label không khả dụng" else label + " " + ranges.joinToString(", ")
        start = end + 1
    }
    val text = parts.joinToString("; ")
    return if (text.length <= 80) text else text.take(78) + "…"
}

internal fun LearningEngine.slotRanges(day: String): List<String> {
    fun clock(slot: Int) = "%02d:%02d".format(slot / 2, (slot % 2) * 30)
    val out = mutableListOf<String>()
    var i = 0
    while (i < 48) {
        if (day[i] != '1') { i++; continue }
        var j = i
        while (j + 1 < 48 && day[j + 1] == '1') j++
        out += clock(i) + "–" + clock(j + 1)
        i = j + 1
    }
    return out
}

internal fun LearningEngine.nextAvailable(config: JSONObject, tomorrow: Boolean): Long {
    val currentCal = now()
    val nowMs = currentCal.timeInMillis
    val base = (currentCal.clone() as Calendar).apply {
        if (tomorrow) {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        }
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    if (config.optBoolean("allDay")) return base.timeInMillis
    val slots = weekSlots(config) ?: return base.timeInMillis
    return LearningEngine.findNextAvailableSlotMillis(slots, nowMs, tomorrow, currentCal.timeZone) { dayIndex(config, it) }
}

internal fun LearningEngine.scheduleFree(c: JSONObject): Boolean =
    c.optString("scheduleMode", "allow") == "control" && !c.optBoolean("allDay") && !inWindow(c)

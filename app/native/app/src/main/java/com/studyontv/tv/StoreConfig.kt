package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal const val DEFAULT_THEME = "kids"
internal val VALID_THEMES = listOf("kids", "dark", "light", "system")

internal fun normalizeTheme(raw: String?): String = when (raw?.trim()) {
    "kids" -> "kids"
    "light", "daylight" -> "light"
    "system" -> "system"
    "dark", "midnight", "nord", "amber" -> "dark"
    else -> DEFAULT_THEME
}

internal fun validateTheme(theme: String): String {
    require(theme in VALID_THEMES) { "Giao diện phải là tiểu học (kids), tối, sáng hoặc theo hệ thống" }
    return theme
}

internal fun defaultConfigJson(): JSONObject = JSONObject()
    .put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("sessionMinutes", 10)
    .put("questionsPerRound", 5).put("roundsPerDay", 3).put("passRatio", 0.6)
    .put("windowStart", "18:30").put("windowEnd", "20:00").put("allDay", true)
    .put("supervisionEnabled", true)
    .put("spacedRepetitionEnabled", false).put("memorizeFirst", false).put("spacedScope", "all")
    // Ưu tiên độ phủ: ra trước các câu chưa từng trả lời đúng, đảm bảo mọi câu trong kho đều được gặp qua một lần (có thể tắt ở bảng phụ huynh)
    .put("coverageFirst", true)
    // Ưu tiên câu mới: xếp các câu chưa từng ra lần nào lên trước (#230, mặc định tắt)
    .put("newFirst", false)
    .put("playMode", "round").put("extraEnabled", true).put("shuffleOptions", false)
    .put("showCountdown", true).put("countdownPosition", "top-right")
    .put("wrongThreshold", 3).put("extraQuestions", 2)
    .put("difficultyRewardEnabled", false)
    .put("difficultyRewards", JSONObject().put("1", 1).put("2", 2).put("3", 3).put("4", 4).put("5", 5))
    .put("praisePhrases", JSONArray(LocalStore.DEFAULT_PRAISE)).put("encouragePhrases", JSONArray(LocalStore.DEFAULT_ENCOURAGE))
    .put("autoNextSeconds", 0).put("soundEffects", true).put("scheduleMode", "allow").put("blockSettingsDuringControl", true).put("theme", DEFAULT_THEME)
    .put("bedtimeEnabled", false).put("bedtimeStart", "21:00").put("bedtimeEnd", "06:00")
    .put("holidayMode", "sunday")
    .put("bootFreeMinutes", 0).put("bootFreeIntervalMinutes", 0)
    .put("dailyLimitEnabled", true).put("roundsLimitEnabled", true)
    .put("restEnabled", false).put("restWatchMinutes", 40).put("restMinutes", 10)
    .put("wrongReviewSeconds", 0).put("wrongAnswerNext", false).put("fontScale", 100).put("childSelectLevel", false)
    .put("trafficAssistEnabled", false).put("backgroundAnchorEnabled", true)
    .put("forceFullscreenGate", false)
    .put("watchWhitelist", JSONArray()).put("allowQuizUnlock", false)
    .put("learningContent", "quiz").put("educationalVideos", JSONArray()).put("videoMinutes", 1)
    .put("quizBanks", JSONArray())
    .put("quizSubjects", JSONArray()).put("quizLevels", JSONArray())
    .put("gradeSubjects", JSONObject())
    .put("timePoints", JSONArray()).put("exemptWindows", JSONArray())
    .put("timezone", "")
    .put("version", 1)

internal fun LocalStore.configImpl(child: String): JSONObject {
    // Mỗi lần trả về bản sao JSONObject mới hoàn toàn, tránh bên gọi sửa trực tiếp đối tượng trả về làm bẩn cache
    configCache[child]?.let { return JSONObject(it) }
    val defaults = defaultConfigJson()
    val saved = try { JSONObject(rawGet(scoped("config", child), "{}")) } catch (_: Exception) { JSONObject() }
    saved.keys().forEach { defaults.put(it, saved.get(it)) }
    defaults.put("theme", normalizeTheme(defaults.optString("theme")))
    val timePattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
    val validStart = timePattern.matches(defaults.optString("windowStart"))
    val validEnd = timePattern.matches(defaults.optString("windowEnd"))
    if (!validStart) defaults.put("windowStart", "18:30")
    if (!validEnd) defaults.put("windowEnd", "20:00")
    if (!timePattern.matches(defaults.optString("bedtimeStart"))) defaults.put("bedtimeStart", "21:00")
    if (!timePattern.matches(defaults.optString("bedtimeEnd"))) defaults.put("bedtimeEnd", "06:00")
    if (!saved.has("allDay") && validStart && validEnd && saved.optString("windowStart") == saved.optString("windowEnd")) defaults.put("allDay", true)
    val migrated = normalizeWeek(saved.optJSONArray("weekSlots"))
        ?: if (saved.has("allDay") || saved.has("windowStart") || saved.has("windowEnd")) {
            val oldDefault = !defaults.optBoolean("allDay") &&
                defaults.optString("windowStart") == "18:30" && defaults.optString("windowEnd") == "20:00"
            if (oldDefault) { defaults.put("allDay", true); fullWeek() }
            else weekFromWindow(defaults.optBoolean("allDay"), defaults.optString("windowStart"), defaults.optString("windowEnd"))
        } else fullWeek()
    defaults.put("weekSlots", migrated)
    if (defaults.optString("holidayMode") !in listOf("sunday", "normal")) {
        defaults.put("holidayMode", "sunday")
    }
    if (defaults.optString("spacedScope") !in listOf("all", "wrong_only")) {
        defaults.put("spacedScope", "all")
    }
    defaults.put("countdownPosition", CountdownOverlay.normalizePosition(defaults.optString("countdownPosition")))
    defaults.put("gradeSubjects", LocalStore.normalizeGradeSubjects(defaults.optJSONObject("gradeSubjects")))
    val snapshot = defaults.toString()
    configCache[child] = snapshot
    return JSONObject(snapshot)
}

private fun weekFromWindow(allDay: Boolean, start: String, end: String): JSONArray {
    fun minutes(value: String): Int? = try { value.split(":").let { it[0].toInt() * 60 + it[1].toInt() } } catch (_: Exception) { null }
    val from = minutes(start) ?: 18 * 60 + 30
    val to = minutes(end) ?: 20 * 60
    val chars = CharArray(48) { index ->
        val minute = index * 30
        val on = allDay || if (from < to) minute in from until to else minute >= from || minute < to
        if (on) '1' else '0'
    }
    val day = String(chars)
    return JSONArray().apply { repeat(7) { put(day) } }
}

private fun fullWeek(): JSONArray = JSONArray().apply { repeat(7) { put("1".repeat(48)) } }

private fun normalizeWeek(raw: JSONArray?): JSONArray? {
    if (raw == null || raw.length() != 7) return null
    val out = JSONArray()
    for (i in 0 until 7) {
        val day = raw.optString(i)
        if (day.length != 48 || day.any { it != '0' && it != '1' }) return null
        out.put(day)
    }
    return out
}

/**
 * Kiểm tra khung giờ học trực tuyến / miễn trừ cho người lớn (Issue #112). Thời gian chính xác đến phút, end < start nghĩa là qua nửa đêm.
 * days dùng thứ thực tế trong tuần: 0 = Thứ Hai ... 6 = Chủ Nhật, không bị ảnh hưởng bởi holidayMode.
 */
private fun normalizeWindows(raw: JSONArray?, counted: Boolean, label: String): JSONArray {
    val out = JSONArray()
    val source = raw ?: return out
    require(source.length() <= 50) { "${label} tối đa 50 mục" }
    val pattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
    for (i in 0 until source.length()) {
        val item = source.optJSONObject(i) ?: throw IllegalArgumentException("Định dạng ${label} không hợp lệ")
        val name = item.optString("name").trim()
        require(name.isNotEmpty() && name.length <= 20) { "Tên ${label} cần dài 1–20 ký tự" }
        val start = item.optString("start")
        val end = item.optString("end")
        require(pattern.matches(start) && pattern.matches(end)) { "${label} cần có thời gian bắt đầu và kết thúc hợp lệ (chính xác đến phút)" }
        require(start != end) { "Thời gian bắt đầu và kết thúc của ${label} không được giống nhau" }
        val days = JSONArray()
        val seen = mutableSetOf<Int>()
        val rawDays = item.optJSONArray("days") ?: JSONArray()
        for (d in 0 until rawDays.length()) {
            val day = rawDays.optInt(d, -1)
            require(day in 0..6) { "Cài đặt thứ trong tuần của ${label} không hợp lệ" }
            if (seen.add(day)) days.put(day)
        }
        require(days.length() > 0) { "Vui lòng chọn thứ trong tuần cho ${label}" }
        val clean = JSONObject()
            .put("id", item.optString("id").trim().takeIf { it.isNotEmpty() && it.length <= 64 }
                ?: ((if (counted) "tp_" else "ex_") + UUID.randomUUID()))
            .put("name", name).put("days", days).put("start", start).put("end", end)
        if (counted) {
            val mode = item.optString("mode", "free")
            require(mode in listOf("free", "counted")) { "Mục đích của ${label} phải là dùng tự do hoặc tính vào hạn mức" }
            clean.put("mode", mode)
            if (mode == "counted") {
                val minutes = item.optInt("dailyMinutes", 0)
                require(minutes in 1..480) { "${label} tính vào hạn mức cần từ 1–480 phút" }
                clean.put("dailyMinutes", minutes)
            }
        }
        out.put(clean)
    }
    return out
}

internal fun LocalStore.saveConfigImpl(input: JSONObject): JSONObject {
    val next = config()
    val ranges = mapOf("dailyMinutes" to 1..480, "dailyFreeMinutes" to 0..120, "sessionMinutes" to 1..120,
        "questionsPerRound" to 1..100, "roundsPerDay" to 1..100,
        "wrongThreshold" to 1..100, "extraQuestions" to 1..100,
        "bootFreeMinutes" to 0..120, "bootFreeIntervalMinutes" to 0..1440,
        "restWatchMinutes" to 1..480, "restMinutes" to 1..120,
        "wrongReviewSeconds" to 0..300, "fontScale" to 75..200, "videoMinutes" to 1..30)
    ranges.forEach { (key, range) ->
        if (input.has(key)) {
            val value = input.getDouble(key)
            require(value.isFinite() && value == value.toInt().toDouble() && value.toInt() in range) { "$key vượt quá phạm vi cho phép" }
            next.put(key, value.toInt())
        }
    }
    val wantsAllDay = if (input.has("allDay")) input.getBoolean("allDay") else next.optBoolean("allDay")
    listOf("windowStart", "windowEnd").forEach { key ->
        if (input.has(key)) {
            val valid = Regex("([01][0-9]|2[0-3]):[0-5][0-9]").matches(input.optString(key))
            require(wantsAllDay || valid) { "Vui lòng nhập thời gian bắt đầu và kết thúc hợp lệ" }
            if (valid) next.put(key, input.getString(key))
        }
    }
    listOf("bedtimeStart", "bedtimeEnd").forEach { key ->
        if (input.has(key)) {
            val v = input.optString(key).trim()
            require(Regex("([01][0-9]|2[0-3]):[0-5][0-9]").matches(v)) { "Vui lòng chọn giờ đi ngủ hợp lệ (HH:mm)" }
            next.put(key, v)
        }
    }
    if (input.has("bedtimeEnabled")) next.put("bedtimeEnabled", input.getBoolean("bedtimeEnabled"))
    if (next.optBoolean("bedtimeEnabled")) {
        require(next.optString("bedtimeStart") != next.optString("bedtimeEnd")) { "Giờ bắt đầu và giờ mở lại vào buổi sáng không được trùng nhau" }
    }
    if (input.has("timezone")) {
        val zone = input.optString("timezone").trim()
        require(zone in DeviceClock.ZONES) { "Múi giờ không được hỗ trợ" }
        next.put("timezone", zone)
    }
    if (input.has("passRatio")) {
        val ratio = input.getDouble("passRatio")
        require(ratio.isFinite() && ratio > 0 && ratio <= 1) { "Tỷ lệ trả lời đúng cần lớn hơn 0 và không vượt quá 100%" }
        next.put("passRatio", ratio)
    }
    if (input.has("learningContent")) {
        require(input.getString("learningContent") in listOf("quiz", "video", "alternate")) { "Chế độ nội dung học không xác định" }
        next.put("learningContent", input.getString("learningContent"))
    }
    if (input.has("educationalVideos")) {
        val urls = input.getJSONArray("educationalVideos")
        require(urls.length() <= 50) { "Tối đa 50 video giáo dục" }
        for (i in 0 until urls.length()) {
            val url = urls.getString(i)
            require(url.length <= 2048 && (url.startsWith("https://") || url.startsWith("http://"))) { "Vui lòng sử dụng liên kết video trực tiếp HTTP/HTTPS" }
            if (LocalOnlyGuard.enabled) {
                require(LocalOnlyGuard.isLocalUrl(url)) { "Phiên bản riêng tư cục bộ (EU Local-Only) chỉ cho phép cấu hình video giáo dục trên máy này hoặc trong mạng LAN" }
            }
        }
        next.put("educationalVideos", urls)
    }
    if (input.has("watchWhitelist")) {
        val raw = input.optJSONArray("watchWhitelist") ?: throw IllegalArgumentException("Định dạng danh sách trắng không hợp lệ")
        val clean = JSONArray()
        WatchWhitelist.normalize((0 until raw.length()).map { raw.optString(it) }).forEach { clean.put(it) }
        next.put("watchWhitelist", clean)
    }
    require(next.optString("learningContent", "quiz") == "quiz" || next.getJSONArray("educationalVideos").length() > 0) { "Chế độ học bằng video cần thêm địa chỉ video" }
    if (input.has("playMode")) {
        require(input.getString("playMode") in listOf("round", "streak", "practice", "count")) { "Chế độ chơi không xác định" }
        next.put("playMode", input.getString("playMode"))
    }
    if (input.has("spacedScope")) {
        val scope = input.optString("spacedScope")
        require(scope in listOf("all", "wrong_only")) { "Phạm vi ôn tập không xác định" }
        next.put("spacedScope", scope)
    }
    if (input.has("countdownPosition")) {
        val pos = input.optString("countdownPosition").trim()
        require(pos in CountdownOverlay.VALID_POSITIONS) { "Vị trí hiển thị đếm ngược không xác định" }
        next.put("countdownPosition", pos)
    }
    listOf(
        "supervisionEnabled", "memorizeFirst", "extraEnabled", "coverageFirst", "newFirst",
        "difficultyRewardEnabled", "allDay", "spacedRepetitionEnabled", "blockSettingsDuringControl",
        "shuffleOptions", "showCountdown", "dailyLimitEnabled", "roundsLimitEnabled", "restEnabled",
        "childSelectLevel", "trafficAssistEnabled", "backgroundAnchorEnabled", "forceFullscreenGate",
        "wrongFirst", "wrongAnswerNext", "allowQuizUnlock", "soundEffects"
    ).forEach {
        if (input.has(it)) next.put(it, input.getBoolean(it))
    }
    for (key in listOf("praisePhrases", "encouragePhrases")) if (input.has(key)) {
        val raw = input.getJSONArray(key)
        val clean = JSONArray()
        for (i in 0 until raw.length()) raw.optString(i).trim().takeIf { it.isNotEmpty() }?.let {
            require(it.length <= 40) { "Mỗi câu khích lệ không quá 40 ký tự" }
            clean.put(it)
        }
        require(clean.length() <= 30) { "Tối đa 30 câu khích lệ" }
        next.put(key, if (clean.length() == 0) JSONArray(if (key == "praisePhrases") LocalStore.DEFAULT_PRAISE else LocalStore.DEFAULT_ENCOURAGE) else clean)
    }
    if (input.has("scheduleMode")) {
        require(input.getString("scheduleMode") in listOf("allow", "control")) { "Mục đích khung giờ không xác định" }
        next.put("scheduleMode", input.getString("scheduleMode"))
    }
    for (key in listOf("quizSubjects", "quizLevels", "quizBanks")) if (input.has(key)) {
        val raw = input.optJSONArray(key) ?: JSONArray()
        val clean = JSONArray()
        for (i in 0 until minOf(raw.length(), 50)) raw.optString(i).trim().takeIf { it.isNotEmpty() && it.length <= (if (key.endsWith("Banks")) 64 else 32) }?.let { value ->
            if (!(0 until clean.length()).any { clean.optString(it) == value }) clean.put(value)
        }
        next.put(key, clean)
    }
    if (input.has("gradeSubjects")) {
        next.put("gradeSubjects", LocalStore.normalizeGradeSubjects(input.optJSONObject("gradeSubjects")))
    }
    if (input.has("weekSlots")) {
        val clean = normalizeWeek(input.optJSONArray("weekSlots")) ?: throw IllegalArgumentException("Định dạng khung giờ khả dụng không hợp lệ")
        next.put("weekSlots", clean)
    }
    if (input.has("timePoints")) next.put("timePoints", normalizeWindows(input.optJSONArray("timePoints"), true, "khung giờ học trực tuyến"))
    if (input.has("exemptWindows")) next.put("exemptWindows", normalizeWindows(input.optJSONArray("exemptWindows"), false, "khung giờ miễn trừ cho người lớn"))
    if (input.has("holidayMode")) {
        require(input.getString("holidayMode") in listOf("sunday", "normal")) { "Quy tắc ngày lễ không xác định" }
        next.put("holidayMode", input.getString("holidayMode"))
    }
    if (input.has("theme")) {
        next.put("theme", validateTheme(input.getString("theme")))
    }
    if (input.has("autoNextSeconds")) {
        val value = input.getInt("autoNextSeconds")
        require(value in 0..30) { "Thời gian tự động sang câu tiếp theo phải từ 0–30 giây, 0 là thủ công" }
        next.put("autoNextSeconds", value)
    }
    if (input.has("difficultyRewards")) {
        val rewards = input.getJSONObject("difficultyRewards")
        for (star in 1..5) {
            val minutes = rewards.getDouble(star.toString())
            require(minutes.isFinite() && minutes in 0.1..120.0) { "Phần thưởng mỗi câu cần từ 0.1–120 phút" }
        }
        next.put("difficultyRewards", rewards)
    }
    next.put("version", next.optInt("version", 1) + 1)
    val snapshot = next.toString()
    set("config", snapshot)
    configCache[activeChild()] = snapshot
    return JSONObject(snapshot)
}

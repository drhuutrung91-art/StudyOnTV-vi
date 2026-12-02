package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Chỉ cộng dồn thời gian đơn điệu trong lúc trình phát thực sự báo đang phát; tua vị trí phát không thể quy đổi thẳng thành phần thưởng. */
class VideoLessons(private val store: LocalStore) {
    companion object {
        fun open(context: android.content.Context) {
            try {
                val lesson = DeviceRuntime.learning.start().optJSONObject("videoLesson") ?: return
                context.startActivity(android.content.Intent(context, EducationalVideoActivity::class.java)
                    .putExtra("lessonId", lesson.getString("id")).putExtra("url", lesson.getString("url"))
                    .apply { if (context !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) })
            } catch (e: Exception) { android.widget.Toast.makeText(context, e.message ?: "Không thể mở video", android.widget.Toast.LENGTH_SHORT).show() }
        }
    }
    fun wanted(config: JSONObject): Boolean = config.optString("learningContent", "quiz") == "video" ||
        (config.optString("learningContent") == "alternate" && store.roundsDoneToday() % 2 == 0)
    fun start(config: JSONObject): JSONObject {
        val requiredMs = config.optLong("videoMinutes", 1).coerceIn(1, 30) * 60000L
        val urls = config.optJSONArray("educationalVideos") ?: JSONArray()
        require(urls.length() > 0) { "Vui lòng nhờ phụ huynh thêm địa chỉ video giáo dục trước" }
        val existing = store.get("video_lesson")
        if (existing.isNotBlank()) {
            val lesson = try { JSONObject(existing) } catch (_: Exception) { null }
            // Chỉ dùng lại nhiệm vụ cũ khi "cùng một ngày + đường dẫn vẫn nằm trong danh sách phụ huynh đã nhập".
            // Khi phụ huynh sửa "Số phút học video mỗi lần" phải có hiệu lực ngay: trước đây đoạn này trả về thẳng nhiệm vụ cũ khiến đổi thời lượng như không đổi;
            // phần đã xem được cắt giữ theo thời lượng mới, không để việc đổi thời lượng làm mất sạch tiến độ hay cho xem miễn phí.
            if (lesson != null && lesson.optLong("day") == store.startOfToday() && inList(lesson.optString("url"), urls)) {
                lesson.put("requiredMs", requiredMs).put("watchedMs", lesson.optLong("watchedMs").coerceIn(0, requiredMs))
                    .put("playing", false).put("tick", SystemClock.elapsedRealtime())
                store.set("video_lesson", lesson.toString())
                return public(lesson)
            }
            store.set("video_lesson", "")
        }
        val index = store.get("video_sequence", "0").toIntOrNull() ?: 0
        val lesson = JSONObject().put("id", UUID.randomUUID().toString()).put("url", urls.getString(index % urls.length()))
            .put("requiredMs", requiredMs).put("watchedMs", 0)
            .put("playing", false).put("tick", SystemClock.elapsedRealtime()).put("day", store.startOfToday())
        store.set("video_lesson", lesson.toString())
        return public(lesson)
    }
    private fun inList(url: String, urls: JSONArray): Boolean = (0 until urls.length()).any { urls.optString(it) == url }
    fun progress(id: String, playing: Boolean): JSONObject {
        val raw = store.get("video_lesson")
        val lesson = if (raw.isBlank()) null else try { JSONObject(raw) } catch (_: Exception) { null }
        // Nhiệm vụ bị xóa / qua ngày / đã đổi sang nhiệm vụ mới: trả về cờ hết hạn để trang phát tự thoát,
        // đừng mỗi giây ném một ngoại lệ - điều đó sẽ làm trẻ bị kẹt ở màn hình đen "Còn cần xem N giây" không thoát ra được.
        if (lesson == null || lesson.optString("id") != id || lesson.optLong("day") != store.startOfToday()) return expired()
        val now = SystemClock.elapsedRealtime()
        val elapsed = (now - lesson.optLong("tick")).coerceIn(0, 2500)
        if (lesson.optBoolean("playing")) lesson.put("watchedMs", minOf(lesson.optLong("requiredMs"), lesson.optLong("watchedMs") + elapsed))
        lesson.put("playing", playing).put("tick", now)
        store.set("video_lesson", lesson.toString())
        return public(lesson)
    }
    fun complete(id: String) {
        val result = progress(id, false)
        require(!result.optBoolean("expired")) { "Nhiệm vụ video đã được cập nhật, vui lòng bắt đầu lại" }
        require(result.optLong("remainingSeconds") == 0L) { "Vui lòng hoàn thành thời lượng học video trước" }
        store.set("video_lesson", "")
        store.set("video_sequence", ((store.get("video_sequence", "0").toIntOrNull() ?: 0) + 1).toString())
    }
    private fun public(lesson: JSONObject): JSONObject = JSONObject().put("id", lesson.getString("id")).put("url", lesson.getString("url"))
        .put("requiredSeconds", (lesson.optLong("requiredMs") + 999) / 1000)
        .put("remainingSeconds", (lesson.optLong("requiredMs") - lesson.optLong("watchedMs") + 999) / 1000)
    /** Nhiệm vụ hết hạn: không kèm remainingSeconds để tránh bị hiểu nhầm là "đã hoàn thành" rồi cấp thưởng */
    private fun expired(): JSONObject = JSONObject().put("expired", true)
}

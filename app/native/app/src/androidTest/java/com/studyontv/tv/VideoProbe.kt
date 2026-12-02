package com.studyontv.tv

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiểm tra nhanh phát video giáo dục công ích (chỉ chạy trên thiết bị thử nghiệm):
 * `adb shell am instrument -w -e video 1 -e url http://10.0.2.2:8765/test.mp4 <runner>`
 *
 * Trang phát dùng LearningEngine của chính thiết bị, nên ở đây phải dùng bộ lưu trữ thật của DeviceRuntime,
 * chạy xong sẽ ghi lại cấu hình trước khi thay đổi. Kiểm tra 3 điều: trình phát có thực sự kết xuất hình ảnh không,
 * thời lượng học trong khi phát có tăng không, và trang phát có bị thoát trực tiếp do nhiệm vụ hết hạn/lỗi phát không.
 * Sẽ tạm xóa khóa từ xa và lượt đang diễn ra, chỉ chạy trên thiết bị thử nghiệm.
 */
object VideoProbe {
    fun run(context: Context, url: String): String = StringBuilder().also { out ->
        DeviceRuntime.ensure(context)
        val store = DeviceRuntime.store
        val engine = DeviceRuntime.learning
        val original = JSONObject(store.config().toString())
        try {
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("sessionMinutes", 10)
                .put("questionsPerRound", 3).put("extraEnabled", false).put("allDay", true).put("roundsPerDay", 100)
                .put("roundsLimitEnabled", false).put("passRatio", 0.6).put("wrongReviewSeconds", 0)
                .put("restEnabled", false).put("dailyLimitEnabled", true).put("playMode", "round")
                .put("scheduleMode", "allow").put("childSelectLevel", false)
                .put("learningContent", "video").put("videoMinutes", 1)
                .put("educationalVideos", JSONArray().put(url)))
            store.set("video_lesson", "")
            store.set("active_round", "")
            store.set("remote_override", "")
            // Khi màn hình tắt, engine sẽ đánh dấu trạng thái là locked và trang phát sẽ từ chối bắt đầu học
            engine.awake(true)
            val started = engine.start()
            val lesson = started.optJSONObject("videoLesson")
            if (lesson == null) {
                out.append("FAIL Không tạo được nhiệm vụ video: ${started.toString().take(300)}\n")
                return@also
            }
            val id = lesson.getString("id")
            out.append("lesson id=$id remaining=${lesson.getLong("remainingSeconds")}\n")
            context.startActivity(Intent(context, EducationalVideoActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("lessonId", id).putExtra("url", url))
            Thread.sleep(12_000)
            val after = engine.videoProgress(id, false)
            out.append(if (after.optBoolean("expired")) "FAIL Nhiệm vụ hết hạn ngoài ý muốn\n"
            else "watched: remaining=${after.getLong("remainingSeconds")} (phải nhỏ hơn 60 rõ rệt)\n")
            val array = JSONArray(Diag.read(context, 80).toString())
            val video = (0 until array.length()).map { array.getString(it) }.filter { it.contains("/Video") }
            if (video.isEmpty()) out.append("FAIL Nhật ký không có bản ghi Video (không kết xuất, cũng không báo lỗi)\n")
            else video.forEach { out.append(it.trim()).append('\n') }
        } finally {
            store.set("video_lesson", "")
            try { engine.saveConfig(original) } catch (e: Exception) { out.append("Khôi phục cấu hình thất bại: ${e.message}\n") }
        }
    }.toString()
}

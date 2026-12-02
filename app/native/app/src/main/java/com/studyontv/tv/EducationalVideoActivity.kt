package com.studyontv.tv

import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView

/**
 * Trang học tập qua video công ích.
 *
 * Phát lỗi không được để khóa chết người dùng: khi MP4 có tiếng không hình, codec không được TV hỗ trợ, hoặc địa chỉ thực chất là một trang web,
 * `VideoView.isPlaying` vẫn có thể là true, thời lượng học cũng không bao giờ tăng, giao diện kẹt mãi ở dòng "Cần xem thêm N giây"
 * và phát lặp vô hạn cùng một video (phản hồi từ người dùng). Do đó ở đây kiểm tra thêm hai việc:
 *  1. Trình phát có thực sự render khung hình đầu tiên chưa (MEDIA_INFO_VIDEO_RENDERING_START);
 *  2. Nhiệm vụ có còn tồn tại không (sau khi qua ngày mới / phụ huynh đặt lại thì nhiệm vụ cũ sẽ hết hạn).
 * Bất kỳ điều kiện nào không thỏa đều báo lỗi rõ ràng và dừng lại, thay vì tiếp tục lặp.
 */
class EducationalVideoActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var video: VideoView
    private lateinit var status: TextView
    private lateinit var complete: Button
    private var resumed = false
    /** Khung hình đầu tiên đã được render ra chưa (kiểm tra màn hình đen) */
    private var renderStarted = false
    private var preparedAt = 0L
    private var openedAt = 0L
    /** Giữ lại lý do sau khi gặp lỗi: tick mỗi giây sẽ ghi đè thanh trạng thái, không thể để thông báo lỗi bị ghi đè mất */
    private var failure = ""
    private val id get() = intent.getStringExtra("lessonId").orEmpty()
    private val tick = object : Runnable {
        override fun run() {
            if (tickOnce()) handler.postDelayed(this, 1000)
        }
    }
    private fun tickOnce(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!checkPlayback(now)) return false
        try {
            val progress = DeviceRuntime.learning.videoProgress(id, video.isPlaying)
            if (progress.optBoolean("expired")) {
                // Nhiệm vụ đã qua ngày hoặc được tạo lại: thoát trang phát để về trang học tập, đừng để trẻ kẹt ở nhiệm vụ không thể tăng thời lượng nữa
                status.text = "Nhiệm vụ xem video đã được cập nhật, vui lòng bắt đầu lại"
                Diag.info("Video", "lesson expired, leaving player id=$id")
                finish()
                return false
            }
            val seconds = progress.optLong("remainingSeconds")
            status.text = if (seconds > 0) "Video giáo dục · Cần xem thêm $seconds giây" else "Đã xem xong, có thể nhận thời gian sử dụng"
            complete.isEnabled = seconds == 0L
        } catch (e: Exception) { fail(e.message ?: "Nhiệm vụ video bị lỗi") ; return false }
        return true
    }
    /** true = vẫn đang phát bình thường; false = đã báo lỗi và dừng lại (không lặp tiếp) */
    private fun checkPlayback(now: Long): Boolean {
        if (failure.isNotEmpty()) return false
        val playing = ::video.isInitialized && video.isPlaying
        val message = when {
            preparedAt > 0 && !renderStarted && playing && now - preparedAt > RENDER_TIMEOUT_MS ->
                "Video có tiếng nhưng không có hình: TV này có thể không hỗ trợ định dạng mã hóa này, vui lòng đổi sang liên kết trực tiếp MP4 mã hóa H.264 hoặc nhờ phụ huynh chuyển sang chế độ làm bài"
            preparedAt > 0 && !renderStarted && now - preparedAt > LOAD_TIMEOUT_MS ->
                "Video mãi không bắt đầu phát, vui lòng xác nhận địa chỉ là tệp mp4 có thể tải trực tiếp và TV có thể truy cập"
            preparedAt == 0L && now - openedAt > LOAD_TIMEOUT_MS ->
                "Tải video quá thời gian, vui lòng kiểm tra liên kết trực tiếp video giáo dục (cần tệp phương tiện như mp4, không phải địa chỉ trang web) và kết nối mạng"
            else -> ""
        }
        if (message.isEmpty()) return true
        fail(message)
        return false
    }
    private fun fail(message: String) {
        failure = message
        status.text = message
        complete.isEnabled = false
        try { if (::video.isInitialized) video.pause() } catch (_: Exception) { }
        Diag.warn("Video", "playback failed: $message url=${intent.getStringExtra("url")}")
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DeviceRuntime.ensure(this)
        openedAt = SystemClock.elapsedRealtime()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL;setPadding(20,20,20,20);setBackgroundColor(TvUi.background(this@EducationalVideoActivity)) }
        status = TvUi.text(this, "Đang tải video giáo dục…", 20f)
        root.addView(status)
        video = VideoView(this).apply {
            // Video công ích là nội dung đa phương tiện thông thường, phải dùng USAGE_MEDIA mới đi qua đầu ra âm thanh chính của TV;
            // một số đầu thu Amlogic (như Tmall Magic Box) không có luồng định tuyến âm thanh trợ năng riêng, dùng
            // USAGE_ASSISTANCE_ACCESSIBILITY sẽ bị mất tiếng hoàn toàn (issue #116).
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            setMediaController(MediaController(this@EducationalVideoActivity))
            setOnPreparedListener { preparedAt = SystemClock.elapsedRealtime();renderStarted = false;if (resumed) start() }
            setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    if (!renderStarted) {
                        renderStarted = true
                        Diag.info("Video", "render start duration=${video.duration}ms url=${intent.getStringExtra("url")}")
                    }
                    true
                } else {
                    false
                }
            }
            setOnCompletionListener {
                when {
                    // Hình ảnh bình thường, chưa đủ thời lượng: phát tiếp video kế tiếp, đây là hành vi đúng của "xem đủ N phút"
                    resumed && renderStarted && failure.isEmpty() && !complete.isEnabled -> start()
                    failure.isEmpty() && !renderStarted -> fail("Video không có hình, đã dừng phát lại; vui lòng đổi sang liên kết trực tiếp MP4 mã hóa H.264 hoặc nhờ phụ huynh chuyển sang chế độ làm bài")
                }
            }
            setOnErrorListener { _, what, extra ->
                fail("Không thể phát video (mã lỗi $what/$extra): vui lòng kiểm tra liên kết trực tiếp video giáo dục có phát được không hoặc nhờ phụ huynh chuyển sang chế độ làm bài")
                true
            }
        }
        root.addView(video, LinearLayout.LayoutParams(-1,0,1f))
        val buttons = LinearLayout(this).apply { gravity=Gravity.CENTER }
        complete = TvUi.button(this, "Hoàn thành học tập, nhận thời gian sử dụng", true) {
            try { DeviceRuntime.learning.completeVideo(id);GateService.refreshNow();finish() }
            catch (e: Exception) { status.text = e.message }
        }.apply { isEnabled=false }
        buttons.addView(complete)
        buttons.addView(TvUi.button(this, "Quay lại") { finish() })
        root.addView(buttons)
        setContentView(root)
        val videoUrl = intent.getStringExtra("url").orEmpty()
        if (LocalOnlyGuard.enabled && !LocalOnlyGuard.isLocalUrl(videoUrl)) {
            fail("Phiên bản riêng tư cục bộ (EU Local-Only) chỉ cho phép phát video giáo dục trên máy này hoặc trong mạng LAN")
        } else {
            video.setVideoPath(videoUrl)
        }
    }
    override fun onResume() {
        super.onResume()
        resumed = true
        val now = SystemClock.elapsedRealtime()
        if (::video.isInitialized && failure.isEmpty() && !complete.isEnabled) {
            if (!renderStarted) {
                if (preparedAt > 0L) preparedAt = now else openedAt = now
            }
            if (preparedAt > 0L && !video.isPlaying) {
                video.start()
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }
    override fun onPause() {
        resumed = false
        handler.removeCallbacks(tick)
        if (::video.isInitialized) video.pause()
        try { DeviceRuntime.learning.videoProgress(id, false) } catch (_: Exception) { }
        super.onPause()
    }
    override fun onDestroy() { handler.removeCallbacks(tick);if (::video.isInitialized) video.stopPlayback();super.onDestroy() }

    private companion object {
        /**
         * Có tiếng không hình: chờ nữa cũng không đợi được khung hình đầu tiên.
         * Phụ thuộc vào `MEDIA_INFO_VIDEO_RENDERING_START` (AOSP MediaPlayer phát ra khi khung hình đầu tiên lên màn hình);
         * phòng khi một TV nào đó không phát callback này, nó chỉ biểu hiện là "xem tới 20 giây thì báo lỗi, không tự phát lại nữa", sẽ không bị khóa chết.
         */
        const val RENDER_TIMEOUT_MS = 20_000L
        /** Thậm chí chưa hoàn tất prepare / mãi không bắt đầu phát */
        const val LOAD_TIMEOUT_MS = 20_000L
    }
}

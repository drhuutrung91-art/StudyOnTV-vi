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
 * 公益视频学习页。
 *
 * 播放失败不能把人锁死：MP4 有声音没画面、编码不被电视支持、地址其实是个网页时，
 * `VideoView.isPlaying` 仍可能是 true，学习时长也永远不涨，界面就停在「还需观看 N 秒」
 * 上无限重播同一条视频（用户反馈）。所以这里额外看两件事：
 *  1. 播放器有没有真的把第一帧渲染出来（MEDIA_INFO_VIDEO_RENDERING_START）；
 *  2. 任务是不是还在（跨天 / 家长重设后旧任务会过期）。
 * 任何一条不成立都明确报错并停下，而不是继续循环。
 */
class EducationalVideoActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var video: VideoView
    private lateinit var status: TextView
    private lateinit var complete: Button
    private var resumed = false
    /** 第一帧是否已经渲染出来（黑屏检测） */
    private var renderStarted = false
    private var preparedAt = 0L
    private var openedAt = 0L
    /** 出错后保留原因：tick 每秒会重写状态栏，不能让错误提示被覆盖掉 */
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
                // 任务跨天或已被重新生成：退出播放页回到学习页，别让孩子卡在一个不会再涨的任务上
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
    /** true = 还在正常播；false = 已经报错并停住（不要继续循环） */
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
            // 公益视频是普通媒体内容，用 USAGE_MEDIA 才能走电视的主音频输出；
            // 部分 Amlogic 盒子（如天猫魔盒）没有独立的无障碍音频路由，用
            // USAGE_ASSISTANCE_ACCESSIBILITY 会表现为完全无声（issue #116）。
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
                    // 画面正常、时长不够：继续播下一条，这是「看满 N 分钟」的应有行为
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
         * 有声音没画面：再等也等不到第一帧。
         * 依赖 `MEDIA_INFO_VIDEO_RENDERING_START`（AOSP MediaPlayer 在第一帧上屏时发出）；
         * 万一某台电视不发这个回调，只会表现为「看到 20 秒就提示、不再自动重播」，不会锁死。
         */
        const val RENDER_TIMEOUT_MS = 20_000L
        /** 连 prepare 都没完成 / 一直没开始播 */
        const val LOAD_TIMEOUT_MS = 20_000L
    }
}

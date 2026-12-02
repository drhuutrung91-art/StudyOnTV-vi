package com.studyontv.tv

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock

/**
 * Hiện tại có thực sự có nội dung đa phương tiện đang phát hay không (video / nhạc).
 *
 * Lý do cần: một số TV tích hợp thẳng trình phát vào Activity màn hình chính. Điển hình là ứng dụng xem phim mặc định trên Hisense VIDAA,
 * bản thân tên gói HOME đã là `com.jamdeo.tv.vod`, khi xem toàn màn hình thì Activity tiền cảnh vẫn là LauncherActivity của chính nó.
 * Nếu chỉ nhìn tên gói sẽ nhận nhầm "đang xem phim" thành "đang dừng ở màn hình chính", dẫn tới không trừ thời gian và đến giờ cũng không bật câu hỏi (issue #66).
 *
 * Xác định bằng phép hợp hai tín hiệu công khai (playerState của AudioPlaybackConfiguration là API ẩn, không dùng được):
 *  1. AudioManager.isMusicActive()
 *  2. getActivePlaybackConfigurations() khác rỗng - danh sách này chỉ chứa các trình phát đang ở trạng thái hoạt động
 *
 * Và cộng thêm độ trễ 10 giây để tránh bộ đếm dao động khi chuyển quảng cáo, đệm dữ liệu hoặc lật trang.
 */
object Playback {
    @Volatile private var lastActiveAt = -1L
    internal const val HYSTERESIS_MS = 10_000L

    /** Phán đoán độ trễ trạng thái phát media: khi chưa từng ghi nhận phát (lastActiveAt < 0), lúc khởi động nguội không nhận nhầm là đang phát (ST-111) */
    internal fun isActiveWithHysteresis(
        playing: Boolean,
        now: Long,
        lastActiveAt: Long,
        hysteresisMs: Long = HYSTERESIS_MS
    ): Boolean = playing || (lastActiveAt >= 0L && now - lastActiveAt < hysteresisMs)

    fun hasActive(context: Context): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val music = musicActive(audio)
        val players = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.activePlaybackConfigurations.isNotEmpty() else false
        } catch (_: Throwable) { false }
        val playing = music || players
        val now = SystemClock.elapsedRealtime()
        if (playing) lastActiveAt = now
        return isActiveWithHysteresis(playing, now, lastActiveAt)
    }

    @Suppress("DEPRECATION")
    private fun musicActive(audio: AudioManager): Boolean = try { audio.isMusicActive } catch (_: Throwable) { false }
}

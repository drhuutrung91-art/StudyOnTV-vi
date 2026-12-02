package com.studyontv.tv

import android.content.Context
import android.os.SystemClock

/**
 * Phía thực thi đồng nguồn giữa "tắt tiếng" và "bật màn hình chặn" (issue #110).
 *
 * Bản thân logic phán đoán là hàm thuần trong [GatePresentation], ở đây chỉ lo thực thi: chỉ khi Gate thực sự hiển thị mới cho phép tiếp tục tắt tiếng,
 * nếu bật cửa sổ thất bại / bị thu gọn thì lập tức bỏ tắt tiếng, đồng thời ghi vào nhật ký chẩn đoán "đã tắt tiếng bao lâu, vì sao không bật lên được".
 * Các mốc thời gian qua nhiều tick đặt ở đây, GateService chỉ điều phối.
 */
object AudioController {
    private var muteMismatchSince = -1L
    private var lastMuteMismatchAt = -1L
    private var lastMuteMismatchLogAt = 0L

    val active: Boolean get() = MediaPause.active
    val mismatchSince: Long get() = muteMismatchSince
    val lastMismatchAt: Long get() = lastMuteMismatchAt

    /** Xóa mốc thời gian của vòng trước khi dịch vụ được tạo lại (khớp vòng đời với trường instance trước đây) */
    fun reset() {
        muteMismatchSince = -1L
        lastMuteMismatchAt = -1L
        lastMuteMismatchLogAt = 0L
    }

    /** Có cho phép tắt tiếng không: Gate đang hiển thị, hoặc trang nhập câu trả lời đang ở foreground */
    fun allowed(gateVisible: Boolean, free: Boolean): Boolean =
        GatePresentation.muteAllowed(gateVisible = gateVisible, inputActive = InputSupport.active, free = free)

    /** Trang học tập là trang duy nhất của ứng dụng cần tạm dừng âm thanh/video; các ứng dụng khác do MediaPause.enforce dự phòng */
    fun syncLearningActivity(free: Boolean, gateExpected: Boolean) {
        if (free) return
        Foreground.learningActivity()?.let { if (gateExpected) MediaPause.pause(it) else MediaPause.release(it) }
    }

    /** Tắt tiếng và hiển thị Gate không đồng nguồn: lập tức bỏ tắt tiếng và ghi lại một dòng dễ đọc (issue #110) */
    fun releaseWithoutGate(service: Context, source: String, gate: Boolean, visible: Boolean,
                           gateFailures: Int, lastGateError: String) {
        val now = SystemClock.elapsedRealtime()
        if (muteMismatchSince < 0) muteMismatchSince = now
        lastMuteMismatchAt = now
        if (now - lastMuteMismatchLogAt > 5000) {
            lastMuteMismatchLogAt = now
            val age = if (MediaPause.lastPauseAt > 0) (now - MediaPause.lastPauseAt) / 1000 else 0
            Diag.warn("Audio", "mute-without-gate($source): đã tắt tiếng ${age}s owners=${MediaPause.ownerCount} gate=$gate " +
                "visible=$visible failures=$gateFailures reason=$lastGateError → release")
        }
        MediaPause.releaseAll(service)
        muteMismatchSince = -1L
    }
}

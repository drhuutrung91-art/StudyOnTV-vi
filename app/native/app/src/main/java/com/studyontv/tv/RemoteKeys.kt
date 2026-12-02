package com.studyontv.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.webkit.WebView

/**
 * Chuyển tiếp phím điều hướng / OK / Quay lại của điều khiển từ xa tới window.TV trong trang học.
 *
 * Lối vào ẩn cho phụ huynh: khi tiêu điểm đã ở trên cùng (↑ không thể di chuyển thêm), nhấn ngắn liên tiếp phím ↑ 5 lần.
 * Trước đây chỉ cần nhấn liên tiếp 5 lần ↑ là kích hoạt, trẻ dễ bấm nhầm mở trang phụ huynh khi di chuyển lên giữa các lựa chọn.
 * Vẫn đếm cả khi trang chưa tải xong (JS trả về null) để đảm bảo luôn vào được lối vào phụ huynh.
 */
class RemoteKeys(private val openParent: () -> Unit) {
    private var upCount = 0
    private var lastUp = 0L

    /** @return true nếu đã xử lý phím này */
    fun handle(web: WebView?, event: KeyEvent): Boolean {
        val code = event.keyCode
        val js = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> "move('left')"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "move('right')"
            KeyEvent.KEYCODE_DPAD_UP -> "move('up')"
            KeyEvent.KEYCODE_DPAD_DOWN -> "move('down')"
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "select()"
            KeyEvent.KEYCODE_BACK -> "back()"
            else -> return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        // Nhấn giữ OK / Quay lại không kích hoạt lặp lại (nhấn giữ ở câu nhiều đáp án sẽ chọn/bỏ chọn qua lại, nút nộp bài sẽ gửi trùng)
        if (event.repeatCount > 0 && (js == "select()" || js == "back()")) return true
        if (code != KeyEvent.KEYCODE_DPAD_UP && event.repeatCount == 0) upCount = 0
        if (web == null) {
            if (code == KeyEvent.KEYCODE_DPAD_UP) countUp(event)
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            web.evaluateJavascript("window.TV?TV.move('up'):null") { result -> if (result != "true") countUp(event) }
        } else {
            web.evaluateJavascript("window.TV&&TV.$js", null)
        }
        return true
    }

    private fun countUp(event: KeyEvent) {
        if (event.repeatCount > 0) return
        val now = SystemClock.elapsedRealtime()
        upCount = if (now - lastUp < 900) upCount + 1 else 1
        lastUp = now
        if (upCount >= 5) { upCount = 0; openParent() }
    }
}

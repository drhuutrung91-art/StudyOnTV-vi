package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebView
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.UUID

object AnswerInput {
    private var target = WeakReference<WebView>(null)
    private var requestId = ""
    private var screen: Class<out Activity>? = null
    var active = false
        private set

    fun owns(activity: Activity): Boolean = active && activity.javaClass == screen &&
        activity.intent?.getStringExtra("requestId") == requestId

    /** Ngôn ngữ đọc / nhận diện của câu hỏi hiện tại; chuỗi rỗng nghĩa là câu hỏi không gắn nhãn, quyết định theo ngôn ngữ hệ thống (#126 hệ thống tiếng Quảng Đông) */
    fun language(): String = try {
        JSONObject(DeviceRuntime.store.get("active_round", "{}")).optJSONObject("question")?.optString("language", "") ?: ""
    } catch (_: Exception) { "" }

    /** Mở một trang nhập liệu native (điện thoại: viết tay / giọng nói; TV: điều khiển từ xa + bộ gõ hệ thống), kết quả trả về trang web qua SOTV_INPUT */
    fun open(context: Context, web: WebView, screen: Class<out Activity>, extras: Intent.() -> Unit = {}) {
        if (active) return
        active = true
        requestId = UUID.randomUUID().toString()
        this.screen = screen
        target = WeakReference(web)
        if (context !is Activity) web.visibility = View.GONE
        try {
            context.startActivity(Intent(context, screen)
                .putExtra("requestId", requestId)
                .apply(extras)
                .apply {
                    // Không thêm MULTIPLE_TASK nữa: nó luôn tạo một task độc lập mới, sau khi trang nhập finish thì task bị gỡ,
                    // foreground lập tức rơi về màn hình chính, firmware như Xiaomi sẽ dựa vào đó buộc dừng toàn bộ ứng dụng (#160).
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                })
        } catch (_: RuntimeException) {
            active = false
            requestId = ""
            this.screen = null
            target.clear()
            web.visibility = View.VISIBLE
            android.widget.Toast.makeText(context, "Tạm thời không thể mở trang nhập liệu, vui lòng thử lại sau", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Trả kết quả về trang web.
     *
     * WebView trên một số TV (như dòng TCL mt5879) khi quay lại từ trang native thì ngữ cảnh JS chưa sẵn sàng,
     * gọi evaluateJavascript một lần sẽ bị mất âm thầm, biểu hiện là "bấm xác nhận quay lại câu hỏi vẫn trống" (issue #64).
     * Ở đây gắn kèm token dùng một lần để chèn lặp lại cho đến khi JS ghi lại window.__sotvAck xác nhận.
     */
    fun complete(id: String, result: JSONObject?) {
        if (id != requestId) return
        Handler(Looper.getMainLooper()).post {
            val view = target.get()
            view?.visibility = View.VISIBLE
            active = false
            requestId = ""
            screen = null
            target.clear()
            GateService.refreshNow()
            if (view == null) return@post
            if (result == null) {
                // Khi hủy nhập mật khẩu hoặc trả lời câu hỏi thì chủ động báo trang web đặt lại (nếu không unlockPending ở trang khóa sẽ kẹt mãi ở trạng thái chờ)
                view.postDelayed({
                    try { view.evaluateJavascript("window.SOTV_INPUT_CANCEL&&window.SOTV_INPUT_CANCEL()", null) } catch (_: Throwable) { }
                }, 120)
                return@post
            }
            val token = UUID.randomUUID().toString()
            val payload = result.toString()
            var attempt = 0
            fun send() {
                                attempt++
                try {
                    view.evaluateJavascript("window.SOTV_INPUT&&SOTV_INPUT($payload,'$token')", null)
                } catch (_: Throwable) { return }
                if (attempt >= 8) return
                view.postDelayed({
                                        try {
                        view.evaluateJavascript("window.__sotvAck==='$token'") { ack ->
                            if (ack == null || !ack.contains("true")) send()
                        }
                    } catch (_: Throwable) { }
                }, (180L * attempt).coerceAtMost(1200L))
            }
            view.postDelayed({ send() }, 120)
        }
    }
}

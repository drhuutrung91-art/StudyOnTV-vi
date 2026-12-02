package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class AnswerInputActivity : Activity() {
    private lateinit var text: EditText
    private lateinit var ink: InkView
    private lateinit var status: TextView
    private lateinit var voiceButton: Button
    /** Nhận dạng ghi âm DeepSeek (chỉ có khi phụ huynh điền Key trong bảng điều khiển); để trống thì dùng bộ nhận dạng hệ thống */
    private var capture: VoiceCapture.Session? = null
    private var delivered = false
    private var voicePending = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val voiceTimeout = Runnable { if (voicePending && !hasWindowFocus()) finish() }
    /** Chế độ mật khẩu phụ huynh (#201): nhập ẩn một dòng, không hiện giọng nói / viết tay */
    private val passwordMode get() = intent.getBooleanExtra("passwordMode", false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(TvUi.background(this@AnswerInputActivity))
        }
        root.addView(TvUi.text(this, if (passwordMode) "Xác minh phụ huynh" else "Nhập đáp án", 26f, bold = true).apply { paint.isFakeBoldText = true })
        // Đồng bộ bản điện thoại với bản TV (#81): mang đề bài sang để hiển thị, đề bài dài sẽ cắt bớt
        val prompt = intent.getStringExtra("prompt").orEmpty()
        if (prompt.isNotBlank()) root.addView(TextView(this).apply {
            text = if (prompt.length > 200) prompt.take(200) + "…" else prompt
            textSize = 15f; setTextColor(TvUi.muted(this@AnswerInputActivity)); maxLines = 3
            setPadding(0, dp(8), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
        text = EditText(this).apply {
            hint = if (passwordMode) "Nhập mật khẩu quản lý của phụ huynh" else "Gõ phím, viết tay hoặc nhập bằng giọng nói"
            minLines = if (passwordMode) 1 else 3; TvUi.field(this)
            inputType = if (passwordMode) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            if (!passwordMode && Build.VERSION.SDK_INT >= 33) isAutoHandwritingEnabled = true
        }
        text.setText(savedInstanceState?.getString("draft") ?: intent.getStringExtra("draft").orEmpty())
        root.addView(text, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        status = TextView(this).apply { setTextColor(TvUi.palette(this@AnswerInputActivity).warn); textSize = 14f; setPadding(0, dp(8), 0, dp(4)) }
        root.addView(status)
        ink = InkView(this)
        if (!passwordMode) {
            val row = LinearLayout(this)
            voiceButton = TvUi.button(this, "Nhập giọng nói") { voice() }
            row.addView(voiceButton, LinearLayout.LayoutParams(0, dp(48), 1f))
            row.addView(TvUi.button(this, "Xóa chữ viết") { ink.clear() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(10) })
            root.addView(row)
            root.addView(TvUi.text(this, "Viết tay đáp án (hỗ trợ công thức, hình vẽ)", 15f, TvUi.muted(this)).apply { setPadding(0, dp(18), 0, dp(8)) })
            root.addView(ink, LinearLayout.LayoutParams(-1, dp(300)))
        }
        lateinit var use: Button
        use = TvUi.button(this, if (passwordMode) "Xác minh mở khóa" else "Dùng đáp án này", true) {
            run {
                if (this@AnswerInputActivity.text.text.isBlank() && !ink.hasInk) {
                    status.text = if (passwordMode) "Vui lòng nhập mật khẩu quản lý của phụ huynh" else "Vui lòng nhập hoặc viết tay đáp án"; return@run
                }
                val draft = this@AnswerInputActivity.text.text.toString()
                val bitmap = ink.snapshot()
                use.isEnabled = false
                Thread {
                    val drawing = if (bitmap == null) "" else {
                        val bytes = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
                        bitmap.recycle()
                        "data:image/png;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                    }
                    val result = JSONObject().put("text", draft).put("drawing", drawing)
                    runOnUiThread {
                        delivered = true
                        AnswerInput.complete(intent.getStringExtra("requestId") ?: "", result)
                        finish()
                    }
                }.start()
            }
        }
        root.addView(use, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(18) })
        root.addView(TvUi.button(this, "Hủy") { finish() }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(TvUi.background(this@AnswerInputActivity)); addView(root) })
        if (intent.getBooleanExtra("voice", false) && savedInstanceState == null) voice()
    }

    /**
     * Nhập giọng nói: nếu bảng điều khiển phụ huynh đã điền DeepSeek Key thì tự ghi âm tải lên nhận dạng (không phụ thuộc dịch vụ nhận dạng hệ thống),
     * nếu chưa điền vẫn dùng bộ nhận dạng hệ thống. Khi đang ghi âm bấm thêm lần nữa để dừng và bắt đầu nhận dạng.
     */
    private fun voice() {
        if (passwordMode) return
        val key = try { SpeechReader.recognizeKey(DeviceRuntime.store) } catch (_: Exception) { "" }
        if (key.isEmpty()) { systemVoice(); return }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 11); return
        }
        capture?.let { session ->
            if (session.active) { session.stop(); voiceButton.text = "Đang nhận diện…"; status.text = ""; return }
        }
        val session = VoiceCapture.Session(key,
            onState = { state ->
                voiceButton.text = if (state == "recording") "Dừng & nhận diện" else "Đang nhận diện…"
                status.text = if (state == "recording") "Đang ghi âm, nói xong hãy bấm lại" else "Đang nhận diện…"
            },
            onResult = { value ->
                capture = null; voiceButton.text = "Nhập giọng nói"; status.text = ""
                text.setText(value); text.setSelection(text.text.length)
            },
            onError = { message ->
                capture = null; voiceButton.text = "Nhập giọng nói"; status.text = message
            })
        if (!session.start()) {
            voiceButton.text = "Nhập giọng nói"
            status.text = "Không có micro khả dụng, chuyển sang nhận diện giọng nói hệ thống"
            systemVoice(); return
        }
        capture = session
    }

    private fun systemVoice() {
        try {
            voicePending = true
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, intent.getStringExtra("language") ?: "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Hãy nói đáp án"), 42)
            handler.postDelayed(voiceTimeout, 120000)
        } catch (e: Exception) {
            voicePending = false
            status.text = "Thiết bị này chưa có dịch vụ nhận diện giọng nói, hãy dùng nút mic trên bàn phím"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 11) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) voice()
        else { status.text = "Chưa có quyền micro, chuyển sang nhận diện giọng nói hệ thống"; systemVoice() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42) { voicePending = false; handler.removeCallbacks(voiceTimeout) }
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val value = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            text.setText(value)
            text.setSelection(text.text.length)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("draft", text.text.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        super.onStop()
        // Không thoát trang trong lúc đang ghi âm / nhận dạng (nếu không kết quả sẽ không trả về được)
        if (!voicePending && capture == null && !isChangingConfigurations && !isFinishing) finish()
    }

    override fun onDestroy() {
        capture?.cancel(); capture = null
        handler.removeCallbacks(voiceTimeout)
        if (!delivered && !isChangingConfigurations) AnswerInput.complete(intent.getStringExtra("requestId") ?: "", null)
        super.onDestroy()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    class InkView(context: Context) : View(context) {
        private val path = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; strokeWidth = 3f * context.resources.displayMetrics.density; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        var hasInk = false
            private set
        init { setBackgroundColor(Color.WHITE) }
        override fun onDraw(canvas: Canvas) { super.onDraw(canvas); canvas.drawPath(path, paint) }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent.requestDisallowInterceptTouchEvent(true)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { path.moveTo(event.x, event.y); path.lineTo(event.x + 0.1f, event.y + 0.1f); hasInk = true }
                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until event.historySize) path.lineTo(event.getHistoricalX(i), event.getHistoricalY(i))
                    path.lineTo(event.x, event.y)
                }
                MotionEvent.ACTION_UP -> { path.lineTo(event.x, event.y); performClick() }
            }
            invalidate(); return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
        fun clear() { path.reset(); hasInk = false; invalidate() }
        fun snapshot(): Bitmap? {
            if (!hasInk || width <= 0 || height <= 0) return null
            val scale = minOf(1f, 1600f / width)
            val bitmap = Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE); canvas.scale(scale, scale); canvas.drawPath(path, paint)
            return bitmap
        }
    }
}

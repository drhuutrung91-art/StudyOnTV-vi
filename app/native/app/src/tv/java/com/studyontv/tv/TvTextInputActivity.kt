package com.studyontv.tv

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Trang nhập đáp án điền khuyết / tự luận bản TV: ô nhập trên web không gõ được bằng remote, ở đây dùng ô nhập gốc để gọi bộ gõ hệ thống,
 * hỗ trợ phím giọng nói trên remote (nếu TV có cài nhận dạng giọng nói). Phím điều hướng di chuyển được giữa ô nhập và các nút bấm.
 */
class TvTextInputActivity : Activity() {
    private lateinit var edit: EditText
    private lateinit var voiceButton: Button
    /** Nhận dạng ghi âm DeepSeek (chỉ có khi phụ huynh điền Key trong bảng điều khiển); để trống thì dùng bộ nhận dạng hệ thống */
    private var capture: VoiceCapture.Session? = null
    private var delivered = false
    private var cancelled = false
    private val requestId get() = intent.getStringExtra("requestId") ?: ""
    /** Chế độ mật khẩu phụ huynh (#201): nhập ẩn một dòng, không cung cấp giọng nói / đáp án nhiều dòng */
    private val passwordMode get() = intent.getBooleanExtra("passwordMode", false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(TvUi.background(this@TvTextInputActivity))
            setPadding((64 * dp).toInt(), (36 * dp).toInt(), (64 * dp).toInt(), (24 * dp).toInt())
        }
        root.addView(TextView(this).apply {
            text = if (passwordMode) "Xác minh phụ huynh" else "Nhập đáp án"
            textSize = 26f; setTextColor(TvUi.foreground(this@TvTextInputActivity))
        })
        val prompt = intent.getStringExtra("prompt").orEmpty()
        if (prompt.isNotBlank()) root.addView(TextView(this).apply {
            text = prompt.take(200); textSize = 16f; setTextColor(TvUi.muted(this@TvTextInputActivity)); maxLines = 3
            setPadding(0, (8 * dp).toInt(), 0, (12 * dp).toInt())
        }, LinearLayout.LayoutParams(-1, -2))
        edit = EditText(this).apply {
            hint = if (passwordMode) "Nhập mật khẩu quản lý của phụ huynh" else "Nhập bằng remote hoặc giọng nói, xong chọn \"Xác nhận\""
            inputType = if (passwordMode) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            minLines = if (passwordMode) 1 else 2; maxLines = if (passwordMode) 1 else 5
            gravity = Gravity.TOP or Gravity.START
            TvUi.field(this)
            setText(savedInstanceState?.getString("draft") ?: intent.getStringExtra("draft").orEmpty())
            setSelection(text.length)
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { finishWith(true); true } else false }
        }
        root.addView(edit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * dp).toInt() })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun add(label: String, primary: Boolean = false, action: () -> Unit) =
            TvUi.button(this, label, primary, action).also { button ->
                row.addView(button, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (8 * dp).toInt(); rightMargin = (8 * dp).toInt() })
            }
        add("Xác nhận", true) { finishWith(true) }
        if (!passwordMode) voiceButton = add("Nói / Thu lại") { voice() }
        add("Xóa") { edit.setText("") }
        add("Hủy") { finishWith(false) }
        root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (20 * dp).toInt() })
        setContentView(root)
        edit.requestFocus()
        edit.post {
            if (!passwordMode && intent.getBooleanExtra("voice", false) && savedInstanceState == null) voice()
            else (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Phím giọng nói / tìm kiếm trên remote vào thẳng nhập giọng nói (chế độ mật khẩu không ghi âm)
        if (!passwordMode && event.action == KeyEvent.ACTION_DOWN && (event.keyCode == KeyEvent.KEYCODE_SEARCH || event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST)) { voice(); return true }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Nhập giọng nói: nếu bảng điều khiển phụ huynh đã điền DeepSeek Key thì tự ghi âm tải lên nhận dạng (TV thường không có bộ nhận dạng hệ thống),
     * nếu chưa điền vẫn dùng bộ nhận dạng hệ thống. Khi đang ghi âm bấm thêm lần nữa để dừng và bắt đầu nhận dạng.
     */
    private fun voice() {
        if (passwordMode) return
        val key = try { SpeechReader.recognizeKey(DeviceRuntime.store) } catch (_: Exception) { "" }
        if (key.isEmpty()) { systemVoice(); return }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 9); return
        }
        capture?.let { session ->
            if (session.active) { session.stop(); voiceButton.text = "Đang nhận diện…"; return }
        }
        val session = VoiceCapture.Session(key,
            onState = { state -> voiceButton.text = if (state == "recording") "Dừng & nhận diện" else "Đang nhận diện…" },
            onResult = { text ->
                capture = null; voiceButton.text = "Nói / Thu lại"
                edit.setText(text); edit.setSelection(edit.text.length)
            },
            onError = { message ->
                capture = null; voiceButton.text = "Nói / Thu lại"
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            })
        if (!session.start()) {
            voiceButton.text = "Nói / Thu lại"
            android.widget.Toast.makeText(this, "TV không có micro khả dụng, chuyển sang nhận diện giọng nói hệ thống", android.widget.Toast.LENGTH_LONG).show()
            systemVoice(); return
        }
        capture = session
    }

    private fun systemVoice() {
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, intent.getStringExtra("language") ?: "vi-VN"), 7)
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, "TV này không hỗ trợ nhận diện giọng nói; phụ huynh có thể nhập DeepSeek Key trong bảng quản trị để dùng AI nhận diện", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 9) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) voice()
        else {
            android.widget.Toast.makeText(this, "Chưa có quyền micro, chuyển sang nhận diện giọng nói hệ thống", android.widget.Toast.LENGTH_LONG).show()
            systemVoice()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7 || resultCode != RESULT_OK) return
        val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        edit.setText(spoken)
        edit.setSelection(edit.text.length)
    }

    private fun finishWith(save: Boolean) {
        if (delivered) return
        delivered = true
        cancelled = !save
        AnswerInput.complete(requestId, if (save) JSONObject().put("text", edit.text.toString()) else null)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("draft", edit.text.toString())
    }

    override fun onDestroy() {
        capture?.cancel(); capture = null
        // Khi thoát bằng phím "Quay lại" trên remote không coi là hủy: mang nội dung đã nhập về, tránh mất công chữ đã gõ (#64)
        if (!delivered && !isChangingConfigurations) {
            // Chế độ mật khẩu bấm phím quay lại = hủy, không được gửi nửa mật khẩu lên coi như thử mở khóa
            if (passwordMode) AnswerInput.complete(requestId, null)
            else {
                val draft = if (::edit.isInitialized) edit.text.toString() else ""
                AnswerInput.complete(requestId, if (draft.isNotBlank()) JSONObject().put("text", draft) else null)
            }
        }
        super.onDestroy()
    }
}

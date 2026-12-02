package com.studyontv.tv

import android.content.Context
import android.webkit.WebView

object InputSupport {
    val active: Boolean get() = AnswerInput.active
    // Kiểm tra whitelist ngôn ngữ nhận dạng giọng nói nằm trong SpeechReader.recognitionLanguage (ngoài whitelist sẽ hạ về ngôn ngữ mặc định và ghi chẩn đoán, #81)
    fun openVoice(context: Context, web: WebView, draft: String, prompt: String, language: String) =
        AnswerInput.open(context, web, AnswerInputActivity::class.java) {
            putExtra("voice", true); putExtra("draft", draft); putExtra("prompt", prompt)
            putExtra("language", SpeechReader.recognitionLanguage(language))
        }
    fun open(context: Context, web: WebView, voice: Boolean) =
        AnswerInput.open(context, web, AnswerInputActivity::class.java) { putExtra("voice", voice) }
    // Bản điện thoại trước đây làm rơi mất đề bài (#81): giữ thống nhất với bản TV, mang theo cả prompt
    fun openText(context: Context, web: WebView, draft: String, prompt: String) =
        AnswerInput.open(context, web, AnswerInputActivity::class.java) {
            putExtra("draft", draft); putExtra("prompt", prompt)
            // Khi câu hỏi không gắn ngôn ngữ sẽ theo ngôn ngữ hệ thống của thiết bị (#126), trước khi vào trang nhập đổi thống nhất sang thẻ trong whitelist
            putExtra("language", SpeechReader.recognitionLanguage(AnswerInput.language()))
        }
    /** Mật khẩu phụ huynh ở trang khóa: nhập ẩn ký tự, không dùng giọng nói / viết tay, kết quả vẫn truyền về qua SOTV_INPUT (#201) */
    fun openPassword(context: Context, web: WebView, prompt: String) =
        AnswerInput.open(context, web, AnswerInputActivity::class.java) {
            putExtra("passwordMode", true); putExtra("prompt", prompt)
        }
}

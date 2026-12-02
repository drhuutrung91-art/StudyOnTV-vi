package com.studyontv.tv

import android.content.Context
import android.webkit.WebView

object InputSupport {
    val active: Boolean get() = AnswerInput.active
    // Kiểm tra whitelist ngôn ngữ nhận dạng giọng nói nằm trong SpeechReader.recognitionLanguage (ngoài whitelist sẽ hạ về ngôn ngữ mặc định và ghi chẩn đoán, #81)
    fun openVoice(context: Context, web: WebView, draft: String, prompt: String, language: String) =
        AnswerInput.open(context, web, TvTextInputActivity::class.java) {
            putExtra("voice", true); putExtra("draft", draft); putExtra("prompt", prompt)
            putExtra("language", SpeechReader.recognitionLanguage(language))
        }
    // Bản TV không có trang viết tay / giọng nói riêng, thống nhất dùng trang nhập văn bản thân thiện với remote
    fun open(context: Context, web: WebView, voice: Boolean) = openText(context, web, "", "")
    fun openText(context: Context, web: WebView, draft: String, prompt: String) =
        AnswerInput.open(context, web, TvTextInputActivity::class.java) {
            putExtra("draft", draft); putExtra("prompt", prompt)
            // Khi câu hỏi không gắn ngôn ngữ sẽ theo ngôn ngữ hệ thống của thiết bị (#126), trước khi vào trang nhập đổi thống nhất sang thẻ trong whitelist
            putExtra("language", SpeechReader.recognitionLanguage(AnswerInput.language()))
        }
    /** Mật khẩu phụ huynh ở trang khóa: nhập ẩn ký tự, không dùng giọng nói, kết quả vẫn truyền về qua SOTV_INPUT (#201) */
    fun openPassword(context: Context, web: WebView, prompt: String) =
        AnswerInput.open(context, web, TvTextInputActivity::class.java) {
            putExtra("passwordMode", true); putExtra("prompt", prompt)
        }
}

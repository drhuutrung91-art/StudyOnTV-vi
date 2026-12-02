package com.studyontv.tv

import android.content.Context

/**
 * Báo cáo sự cố từ xa đã được tắt hoàn toàn ở bản Việt hóa để đảm bảo quyền riêng tư
 * (không nhúng SDK bên thứ ba và không gửi dữ liệu về máy chủ ngoài).
 */
object BuglyInit {
    fun init(context: Context) { }

    fun initWithConsent(context: Context) { }

    fun reportPermissionLost(name: String, detail: String) { }

    fun revoke(context: Context) {
        Prefs.setBuglyConsent(context, false)
    }
}

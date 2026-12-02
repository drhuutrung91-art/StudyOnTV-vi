package com.studyontv.tv

import android.content.Context

/**
 * Nguồn phát hành Pgyer cũ đã được gỡ bỏ hoàn toàn ở bản Việt hóa `StudyOnTV-vi`.
 * Giữ stub tương thích tối thiểu; mọi tải thủ công đều trỏ tới GitHub Releases của `drhuutrung91-art/StudyOnTV-vi`.
 */
object Pgyer {
    val pageUrl: String get() = Updater.RELEASES_FALLBACK_URL
    const val USER_AGENT = Updater.USER_AGENT

    fun info(context: Context, current: String, currentCode: Int): Updater.Info? = null
}

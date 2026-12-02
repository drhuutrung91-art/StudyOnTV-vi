package com.studyontv.tv

import android.content.Context
import java.io.File

/**
 * Bộ phát hiện lỗi sập ứng dụng (crash).
 *
 * Khi tiến trình khởi động, cài đặt UncaughtExceptionHandler:
 *   1. Ghi bản tóm tắt lỗi (tên lớp + thông báo) vào tệp đánh dấu filesDir/crash_pending
 *   2. Gọi lại handler gốc (để hệ thống tiếp tục xử lý)
 *
 * Lần khởi động tiếp theo, MainActivity đọc tệp này; nếu tồn tại sẽ bật hộp thoại hỏi người dùng có gửi báo cáo hay không.
 * Người dùng xác nhận -> Diag.uploadPendingCrash() tải lên máy chủ ở nền và xóa tệp đánh dấu.
 * Người dùng từ chối -> chỉ xóa tệp đánh dấu, không tải lên.
 */
object CrashDetector {
    private const val PENDING_FILE = "crash_pending"

    fun install(context: Context) {
        val appCtx = context.applicationContext
        val original = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val summary = buildString {
                    append(throwable.javaClass.name)
                    throwable.message?.let { append(": ").append(it.take(200)) }
                    append("\n")
                    throwable.stackTrace.take(8).forEach { append("  at $it\n") }
                }
                File(appCtx.filesDir, PENDING_FILE).writeText(summary)
                Diag.error("Crash", "uncaught: ${throwable.javaClass.simpleName} ${throwable.message}")
            } catch (_: Exception) { }
            original?.uncaughtException(thread, throwable)
        }
    }

    fun hasPending(context: Context): Boolean =
        File(context.filesDir, PENDING_FILE).exists()

    fun readAndClear(context: Context): String {
        val f = File(context.filesDir, PENDING_FILE)
        val text = try { f.readText() } catch (_: Exception) { "" }
        f.delete()
        return text
    }

    fun clear(context: Context) {
        File(context.filesDir, PENDING_FILE).delete()
    }

    /**
     * Ghi lại bản tóm tắt lỗi vào tệp pending.
     * Gọi khi tải lên thất bại để thử lại ở lần khởi động tiếp theo.
     */
    fun writePending(context: Context, summary: String) {
        try {
            File(context.filesDir, PENDING_FILE).writeText(summary)
        } catch (_: Exception) { }
    }
}

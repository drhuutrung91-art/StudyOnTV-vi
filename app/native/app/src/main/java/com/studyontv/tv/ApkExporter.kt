package com.studyontv.tv

import android.annotation.TargetApi
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Xuất gói cài đặt ra thư mục "Downloads" của hệ thống để nhận một content:// URI không phụ thuộc vào vòng đời tiến trình này (#206).
 *
 * Khi chuyển `ACTION_VIEW` cho trình cài đặt hệ thống, `content://<package>.apk/...` phụ thuộc vào
 * quyền tạm thời `FLAG_GRANT_READ_URI_PERMISSION`, mà quyền này gắn trên UID của bên cấp quyền (ứng dụng này).
 * Thực tế đo trên Xiaomi TV MiTV-MFTR0 / Android 14 cho thấy trong vài chục mili-giây sau `startActivity`, hệ thống sẽ buộc dừng ứng dụng này,
 * system_server lập tức thu hồi toàn bộ quyền tạm thời của UID đó; trình cài đặt đọc URI sẽ ném SecurityException và crash ngay,
 * người dùng chỉ thấy thông báo "Kiểm tra gói cài đặt thất bại".
 *
 * Sau khi ghi vào `MediaStore.Downloads`, URI thuộc về MediaProvider: trình cài đặt hệ thống mặc nhiên đọc được,
 * tiến trình này bị kill cũng không ảnh hưởng, cắt đứt chuỗi lỗi từ gốc. Đồng thời tệp nằm ở thư mục "Downloads" công cộng,
 * phòng trường hợp một số ROM không nhận URI này thì người dùng vẫn có thể mở trình quản lý tệp để cài thủ công.
 */
object ApkExporter {

    const val MIME_APK = "application/vnd.android.package-archive"

    /** Từ Android 10 trở đi, ghi vào MediaStore.Downloads không cần quyền lưu trữ; hệ thống cũ hơn trả về null để bên gọi lùi về provider riêng. */
    internal fun supportsPublicDownloads(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.Q

    /**
     * Tên tệp trong thư mục "Downloads", kèm số phiên bản để người dùng dễ nhận biết bản nào trong trình quản lý tệp.
     * Các ký tự không hợp lệ trong số phiên bản được đổi thống nhất thành `-` để tránh MediaStore từ chối hoặc sinh tên lạ.
     */
    internal fun downloadDisplayName(versionName: String): String {
        val clean = versionName.trim().ifEmpty { "unknown" }.replace(Regex("[^0-9A-Za-z._-]"), "-")
        return "StudyOnTV-$clean.apk"
    }

    /**
     * Sao chép vào thư mục "Downloads" công cộng và trả về media URI; bất kỳ bước nào thất bại đều trả về null,
     * bên gọi dựa vào đó để lùi về đường dẫn cũ `content://<package>.apk/...`.
     */
    fun publishToDownloads(ctx: Context, file: File, versionName: String): Uri? {
        if (!supportsPublicDownloads()) return null
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return try {
            insert(ctx, file, downloadDisplayName(versionName))
        } catch (e: Exception) {
            Diag.warn("Install", "publish to Downloads failed: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun insert(ctx: Context, file: File, displayName: String): Uri? {
        val resolver = ctx.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // Xóa mục cũ cùng tên trước, nếu không mỗi lần cập nhật sẽ tích thêm một bản trong "Downloads".
        // Mục không phải do ứng dụng này chèn vào sẽ không xóa được và ném ngoại lệ, cứ bỏ qua -- MediaStore sẽ tự đổi tên mục mới.
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(displayName),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    runCatching {
                        resolver.delete(android.content.ContentUris.withAppendedId(collection, id), null, null)
                    }
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_APK)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // Trong lúc IS_PENDING=1 các ứng dụng khác không thấy mục này, ghi xong mới đặt về 0 để tránh trình cài đặt đọc phải tệp dở dang
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output, 64 * 1024) }
            } ?: error("openOutputStream returned null")
        }.isSuccess
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        val publish = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        runCatching { resolver.update(uri, publish, null, null) }
        Diag.info("Install", "apk published to Downloads: $displayName")
        return uri
    }
}

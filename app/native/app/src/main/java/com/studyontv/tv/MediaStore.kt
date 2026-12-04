package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Lưu trữ tệp cục bộ cho ảnh minh họa câu hỏi và ảnh viết tay bài tự luận.
 *
 * Trước đây ảnh minh họa và PNG viết tay dạng `data:image/...;base64,...` nặng vài trăm KB được nhét thẳng vào `questions.details`
 * và `reviews.payload` trong SQLite: vừa dễ làm tràn giới hạn `CursorWindow` 2 MB của Android SQLite, vừa khiến truy vấn danh sách và bộ nhớ tăng vọt.
 * Nay lưu xuống đĩa theo mã SHA-256 của nội dung vào thư mục riêng của ứng dụng, trong DB chỉ lưu đường dẫn ngắn `/api/media/<sha256>.<ext>`, ảnh giống nhau tự động khử trùng;
 * chỉ chuyển ngược lại `data:image/...` khi cần xuất sao lưu hoặc gửi tới mô hình đa phương thức bên ngoài.
 */
object MediaStore {
    const val PREFIX = "/api/media/"

    private val NAME_PATTERN = Regex("^[0-9a-f]{64}\\.(webp|jpg|png|gif)$")
    private val ASSET_IMAGE_PATTERN = Regex("^/assets/img/[a-z0-9_-]+\\.(?:svg|png|webp|jpg)$")

    /**
     * Quét các tham chiếu phương tiện trong văn bản JSON. Hàm `org.json.JSONObject.toString()` có sẵn của Android sẽ escape `/` thành `\/`,
     * vì vậy phải nhận diện đồng thời cả `/api/media/...` lẫn `\/api\/media\/...`, nếu không bước dọn tệp mồ côi sẽ xóa nhầm ảnh vẫn đang được sử dụng.
     */
    private val JSON_REF_PATTERN = Regex("""(?:/|\\/)api(?:/|\\/)media(?:/|\\/)([0-9a-f]{64}\.(?:webp|jpg|png|gif))""")

    fun isValidName(name: String): Boolean = NAME_PATTERN.matches(name)

    fun isMediaPath(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith(PREFIX) && NAME_PATTERN.matches(trimmed.substring(PREFIX.length))
    }

    /**
     * Giải mã Base64 tương thích cả Android API 21+ lẫn kiểm thử đơn vị JVM thuần:
     * dưới cấu hình `unitTests.isReturnDefaultValues = true`, hàm rỗng `Base64.decode` của `android.jar` sẽ trả về `null`,
     * khi đó lùi về dùng thư viện chuẩn JVM `java.util.Base64`.
     */
    @Suppress("NewApi")
    internal fun decodeBase64(raw: String): ByteArray {
        val clean = raw.trim()
        require(clean.isNotEmpty()) { "Dữ liệu hình ảnh trống" }
        try {
            val decoded = android.util.Base64.decode(clean, android.util.Base64.DEFAULT)
            if (decoded != null) return decoded
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (_: Throwable) {
            // Lùi về java.util.Base64 trong môi trường unit test JVM thuần
        }
        val compact = buildString(clean.length) {
            for (ch in clean) if (!ch.isWhitespace()) append(ch)
        }
        return java.util.Base64.getDecoder().decode(compact)
    }

    @Suppress("NewApi")
    internal fun encodeBase64(bytes: ByteArray): String {
        try {
            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            if (encoded != null) return encoded
        } catch (_: Throwable) {
            // Lùi về java.util.Base64 trong môi trường unit test JVM thuần
        }
        return java.util.Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * Phân tích `data:image/(webp|jpeg|jpg|png|gif);base64,<payload>` và ghi nguyên tử ra đĩa theo SHA-256,
     * trả về `/api/media/<sha256>.<ext>`. Không dùng regex khớp cả chuỗi văn bản lớn, tránh chuỗi cỡ hàng trăm KB gây tràn ngăn xếp regex.
     */
    fun saveDataUrl(dir: File, dataUrl: String, maxDecodedBytes: Int = 2_000_000): String {
        val trimmed = dataUrl.trim()
        val prefix = "data:image/"
        val marker = ";base64,"
        val markerIndex = trimmed.indexOf(marker, ignoreCase = true)
        require(trimmed.startsWith(prefix, ignoreCase = true) && markerIndex > prefix.length) { "Định dạng hình ảnh không được hỗ trợ" }
        val subtype = trimmed.substring(prefix.length, markerIndex).lowercase(Locale.US)
        val ext = when (subtype) {
            "jpeg", "jpg" -> "jpg"
            "webp" -> "webp"
            "png" -> "png"
            "gif" -> "gif"
            else -> throw IllegalArgumentException("Định dạng hình ảnh không được hỗ trợ: $subtype")
        }
        val payload = trimmed.substring(markerIndex + marker.length)
        val bytes = decodeBase64(payload)
        require(bytes.isNotEmpty() && bytes.size <= maxDecodedBytes) { "Kích thước hình ảnh vượt quá giới hạn" }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it) }
        val name = "$sha256.$ext"
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw IllegalStateException("Không thể tạo thư mục media")
        }
        val target = File(dir, name)
        if (!target.exists() || target.length() != bytes.size.toLong()) {
            val temp = File(dir, "$name.${UUID.randomUUID()}.tmp")
            try {
                temp.outputStream().use { out ->
                    out.write(bytes)
                    try { out.fd.sync() } catch (_: Exception) { }
                }
                if (!temp.renameTo(target)) {
                    // Hệ thống tệp Windows có thể trả về false khi renameTo nếu đích đã tồn tại
                    if (!target.exists() || target.length() != bytes.size.toLong()) {
                        target.delete()
                        if (!temp.renameTo(target)) temp.copyTo(target, overwrite = true)
                    }
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
        return "$PREFIX$name"
    }

    /**
     * Chuẩn hóa tham chiếu ảnh câu hỏi: giữ nguyên đường dẫn phương tiện cục bộ và liên kết ngoài hợp lệ, tự động lưu chuyển `data:image/` thành tệp cục bộ.
     */
    fun normalizeImageRef(
        dir: File,
        raw: String,
        maxDataUrlLen: Int = 900_000,
        maxDecodedBytes: Int = 650_000,
        label: String = "Hình minh họa"
    ): String {
        val value = raw.trim()
        if (value.isEmpty()) return ""
        if (isMediaPath(value)) return value
        if (ASSET_IMAGE_PATTERN.matches(value)) return value
        if ((value.startsWith("https://") || value.startsWith("http://")) && value.length <= 2048) return value
        if (value.startsWith("data:image/", ignoreCase = true) && value.length <= maxDataUrlLen) {
            return try {
                saveDataUrl(dir, value, maxDecodedBytes)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Địa chỉ ${label} không hợp lệ")
            }
        }
        throw IllegalArgumentException("Địa chỉ ${label} không hợp lệ")
    }

    /** Đọc byte phương tiện và MIME nghiêm ngặt theo danh sách trắng tên tệp, chặn đứng tấn công duyệt thư mục. */
    fun readMedia(dir: File, name: String): Pair<ByteArray, String>? {
        if (!NAME_PATTERN.matches(name)) return null
        val file = File(dir, name)
        if (!file.isFile) return null
        val canonicalDir = try { dir.canonicalFile } catch (_: Exception) { return null }
        val canonicalFile = try { file.canonicalFile } catch (_: Exception) { return null }
        if (canonicalFile.parentFile != canonicalDir) return null
        val mime = when (name.substringAfterLast('.')) {
            "webp" -> "image/webp"
            "jpg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            else -> return null
        }
        val bytes = try { canonicalFile.readBytes() } catch (_: Exception) { return null }
        return bytes to mime
    }

    /**
     * Khôi phục `/api/media/...` thành `data:<mime>;base64,...` (dùng khi xuất sao lưu toàn máy, xuất ngân hàng câu hỏi, gửi mô hình thị giác bên ngoài chấm bài).
     * Đường dẫn không phải phương tiện giữ nguyên trả về; nếu tệp cục bộ đã mất trả về chuỗi rỗng.
     */
    fun toDataUrl(dir: File, ref: String): String {
        val trimmed = ref.trim()
        if (!isMediaPath(trimmed)) return ref
        val name = trimmed.substring(PREFIX.length)
        val (bytes, mime) = readMedia(dir, name) ?: return ""
        return "data:$mime;base64,${encodeBase64(bytes)}"
    }

    /** Khi xuất ngân hàng câu hỏi / sao lưu toàn máy, nhúng nội tuyến lại các tham chiếu phương tiện cục bộ của câu hỏi thành Data URL để JSON xuất ra có thể nhập độc lập trên thiết bị khác. */
    fun inlineQuestionMedia(dir: File, item: JSONObject): JSONObject {
        val copy = JSONObject(item.toString())
        val image = copy.optString("image")
        if (image.isNotEmpty()) {
            copy.put("image", toDataUrl(dir, image))
        }
        val images = copy.optJSONArray("images")
        if (images != null) {
            val inlinedImages = JSONArray()
            for (i in 0 until images.length()) {
                val raw = images.optString(i)
                if (raw.isEmpty()) continue
                val converted = toDataUrl(dir, raw)
                if (converted.isNotEmpty()) inlinedImages.put(converted)
            }
            copy.put("images", inlinedImages)
            if (copy.optString("image").isEmpty() && inlinedImages.length() > 0) {
                copy.put("image", inlinedImages.getString(0))
            }
        }
        val optionImages = copy.optJSONArray("optionImages")
        if (optionImages != null) {
            // Ảnh minh họa các lựa chọn phải khớp từng chỉ số một với danh sách lựa chọn, vị trí trống hoặc tệp thiếu giữ nguyên chuỗi rỗng, không được nén chỉ số
            val inlinedOptions = JSONArray()
            for (i in 0 until optionImages.length()) {
                val raw = optionImages.optString(i)
                inlinedOptions.put(if (raw.isEmpty()) "" else toDataUrl(dir, raw))
            }
            copy.put("optionImages", inlinedOptions)
        }
        return copy
    }

    fun collectMediaNamesFromJson(raw: String, out: MutableSet<String>) {
        if (raw.isEmpty() || !raw.contains("media")) return
        for (match in JSON_REF_PATTERN.findAll(raw)) {
            out.add(match.groupValues[1])
        }
    }

    /** Dọn dẹp các tệp phương tiện mồ côi không còn được ngân hàng câu hỏi, bản ghi chấm bài hay tác vụ đang chạy tham chiếu, trả về số lượng đã xóa. */
    fun pruneUnreferenced(dir: File, referenced: Set<String>): Int {
        if (!dir.exists()) return 0
        val files = dir.listFiles() ?: return 0
        var removed = 0
        val now = System.currentTimeMillis()
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (NAME_PATTERN.matches(name) && name !in referenced) {
                if (file.delete()) removed++
            } else if (name.endsWith(".tmp") && now - file.lastModified() > 300_000L) {
                file.delete()
            }
        }
        return removed
    }
}

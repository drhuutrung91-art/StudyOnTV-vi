package com.studyontv.parent

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Tải APK thiết bị học mới nhất phục vụ cài đặt một chạm qua ADB không dây:
 * 1. Đọc manifest `update.json` từ `drhuutrung91-art/StudyOnTV-vi` (jsDelivr CDN + raw.githubusercontent);
 * 2. Hỗ trợ phụ huynh chọn trực tiếp tệp `.apk` cục bộ đã tải sẵn trên điện thoại (không cần Internet).
 */
object ReleaseApkFetcher {
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; StudyOnTV-Parent) AppleWebKit/537.36"
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L
    private const val MAX_REDIRECTS = 6

    private val MANIFEST_URLS = listOf(
        "https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/update.json",
        "https://raw.githubusercontent.com/drhuutrung91-art/StudyOnTV-vi/main/update.json"
    )

    data class ReleaseMeta(
        val flavor: TvProvisioner.TargetFlavor,
        val version: String,
        val downloadUrl: String,
        val sha256: String,
        val expectedSize: Long,
        val source: String
    )

    fun fetchLatestMeta(flavor: TvProvisioner.TargetFlavor): ReleaseMeta {
        if (BuildConfig.LOCAL_ONLY) {
            throw IOException("Phiên bản chỉ cục bộ (EU Local-Only) không tải APK từ Internet, hãy chọn «Gói cài đặt cục bộ»")
        }
        val errors = ArrayList<String>()
        for (url in MANIFEST_URLS) {
            try {
                fetchFromManifest(url, flavor)?.let { return it }
            } catch (e: Exception) {
                errors.add("${URL(url).host}: ${e.message}")
            }
        }
        throw IOException("Hãy chọn «Gói cài đặt cục bộ» (file HocTruocXemSau-AndroidTV-vi.apk trên điện thoại) để cài đặt bản tiếng Việt cho TV")
    }

    private fun fetchFromManifest(manifestUrl: String, flavor: TvProvisioner.TargetFlavor): ReleaseMeta? {
        val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val root = JSONObject(text)
            val version = root.optString("version").trim().removePrefix("v").ifEmpty { "latest" }
            val asset = root.optJSONObject("assets")?.optJSONObject(flavor.manifestKey) ?: return null
            val dl = asset.optString("url").trim()
            if (!dl.startsWith("https://")) return null
            ReleaseMeta(
                flavor = flavor,
                version = version,
                downloadUrl = dl,
                sha256 = asset.optString("sha256").trim().lowercase(Locale.ROOT),
                expectedSize = asset.optLong("size", 0L).coerceAtLeast(0L),
                source = "GitHub Release"
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Tải xuống và lưu đệm APK mục tiêu, kiểm tra magic ZIP và SHA-256 (nếu có).
     */
    fun downloadApk(
        context: Context,
        meta: ReleaseMeta,
        onProgress: (percent: Int) -> Unit
    ): File {
        if (BuildConfig.LOCAL_ONLY) {
            throw IOException("Phiên bản chỉ cục bộ (EU Local-Only) không cho phép tải APK qua mạng")
        }
        val dir = File(context.cacheDir, "apks").apply { mkdirs() }
        val safeVersion = meta.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "studyontv-${meta.flavor.manifestKey}-v$safeVersion.apk")

        if (isValidCachedApk(target, meta.sha256, meta.expectedSize)) {
            onProgress(100)
            return target
        }

        val tmp = File(dir, "${target.name}.downloading")
        if (tmp.exists()) tmp.delete()

        var currentUrl = meta.downloadUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (true) {
                val u = URL(currentUrl)
                require(u.protocol == "https") { "Chỉ cho phép tải gói cài đặt qua HTTPS" }
                val c = (u.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 25_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                val code = c.responseCode
                if (code in 301..308) {
                    val loc = c.getHeaderField("Location").orEmpty().trim()
                    c.disconnect()
                    if (loc.isEmpty() || ++redirects > MAX_REDIRECTS) {
                        throw IOException("Lỗi chuyển hướng khi tải xuống (HTTP $code)")
                    }
                    currentUrl = URL(u, loc).toString()
                    continue
                }
                if (code !in 200..299) {
                    c.disconnect()
                    throw IOException("Tải gói cài đặt thất bại (HTTP $code)")
                }
                conn = c
                break
            }

            val active = conn!!
            val total = active.contentLengthLong.takeIf { it > 0L } ?: meta.expectedSize
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            var lastPct = -1
            val buf = ByteArray(16 * 1024)

            active.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        written += n
                        if (written > MAX_APK_BYTES) {
                            throw IOException("Dung lượng gói cài đặt vượt quá giới hạn 150MB, đã dừng")
                        }
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        if (total > 0L) {
                            val pct = ((written * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            if (written < 1024L || !hasZipMagic(tmp)) {
                throw IOException("Tệp tải về không phải gói cài đặt APK hợp lệ")
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (meta.sha256.length == 64 && !actualSha.equals(meta.sha256, ignoreCase = true)) {
                throw IOException("Kiểm tra SHA-256 của gói cài đặt không khớp, vui lòng thử lại")
            }

            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    /** Sao chép APK cục bộ do phụ huynh chọn qua trình chọn tệp hệ thống vào bộ nhớ đệm và kiểm tra định dạng. */
    fun copyLocalApk(context: Context, uri: Uri): File {
        val dir = File(context.cacheDir, "apks").apply { mkdirs() }
        val dst = File(dir, "local-selected.apk")
        val tmp = File(dir, "local-selected.apk.tmp")
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Không thể đọc tệp APK đã chọn")
            var total = 0L
            val buf = ByteArray(16 * 1024)
            stream.use { input ->
                FileOutputStream(tmp).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_APK_BYTES) throw IOException("Tệp vượt quá giới hạn 150MB")
                        output.write(buf, 0, n)
                    }
                }
            }
            if (total < 1024L || !hasZipMagic(tmp)) {
                throw IOException("Tệp đã chọn không phải là gói cài đặt Android APK hợp lệ")
            }
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            return dst
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    private fun isValidCachedApk(file: File, expectedSha256: String, expectedSize: Long): Boolean {
        if (!file.isFile || file.length() < 1024L || !hasZipMagic(file)) return false
        if (expectedSize > 0L && file.length() != expectedSize) return false
        if (expectedSha256.length == 64) {
            val sha = sha256Hex(file)
            if (!sha.equals(expectedSha256, ignoreCase = true)) return false
        }
        return true
    }

    internal fun hasZipMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        val header = ByteArray(4)
        FileInputStream(file).use { fis ->
            if (fis.read(header) != 4) return false
        }
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

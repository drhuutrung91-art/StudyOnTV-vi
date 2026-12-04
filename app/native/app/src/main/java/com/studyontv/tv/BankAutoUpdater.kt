package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tự động kiểm tra và cập nhật bộ câu hỏi Lớp 2 trực tuyến khi mở ứng dụng (chỉ chạy ở bản chuẩn,
 * bỏ qua ở bản Offline Local-Only). Chỉ tải lại khi nội dung thay đổi theo mã SHA-256.
 */
object BankAutoUpdater {
    internal const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val KEY_LAST_CHECK = "bank_auto_sync_at"
    private const val KEY_LAST_HASH = "bank_auto_sync_hash"
    private val URLS = listOf(
        "https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/data/lop2-vietnam.json",
        "https://raw.githubusercontent.com/drhuutrung91-art/StudyOnTV-vi/main/data/lop2-vietnam.json"
    )
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sotv-bank-sync").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)

    internal fun shouldSync(localOnly: Boolean, nowMs: Long, lastCheckMs: Long): Boolean {
        if (localOnly) return false
        return lastCheckMs <= 0L || nowMs - lastCheckMs >= CHECK_INTERVAL_MS
    }

    internal fun hasBankChanged(newHash: String, savedHash: String): Boolean =
        newHash.isNotEmpty() && newHash != savedHash

    internal fun parseBankItems(rawJson: String): JSONArray? = try {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) JSONArray(trimmed)
        else JSONObject(trimmed).optJSONArray("items")
    } catch (_: Exception) {
        null
    }

    internal fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun syncIfNeeded(context: Context?) {
        val ctx = context?.applicationContext ?: return
        if (LocalOnlyGuard.enabled) return
        val store = try { DeviceRuntime.store } catch (_: Throwable) { return }
        val now = System.currentTimeMillis()
        val lastCheck = store.get(KEY_LAST_CHECK, "0").toLongOrNull() ?: 0L
        if (!shouldSync(LocalOnlyGuard.enabled, now, lastCheck)) return
        if (!running.compareAndSet(false, true)) return
        worker.execute {
            try {
                store.set(KEY_LAST_CHECK, System.currentTimeMillis().toString())
                val raw = fetchFirstAvailable() ?: return@execute
                val hash = sha256(raw)
                val prevHash = store.get(KEY_LAST_HASH, "")
                if (!hasBankChanged(hash, prevHash)) return@execute
                val items = parseBankItems(raw) ?: return@execute
                if (items.length() == 0) return@execute
                store.importQuestions(items)
                store.set(KEY_LAST_HASH, hash)
                Diag.info("BankSync", "Đã tự động cập nhật kho đề online (${items.length()} câu)")
            } catch (e: Exception) {
                Diag.warn("BankSync", "Kiểm tra kho đề online thất bại: ${e.message}")
            } finally {
                running.set(false)
            }
        }
    }

    private fun fetchFirstAvailable(): String? {
        for (urlStr in URLS) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "StudyOnTV-vi")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    if (conn.responseCode !in 200..299) continue
                    val bytes = conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var n: Int
                        while (input.read(buf).also { n = it } >= 0 && out.size() < 10_000_000) {
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    return String(bytes, Charsets.UTF_8)
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
            }
        }
        return null
    }
}

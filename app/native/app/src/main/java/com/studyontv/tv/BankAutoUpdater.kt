package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 官方题库同步：成功间隔与失败退避分开记账，网络和 SQLite 均不占用界面线程。 */
object BankAutoUpdater {
    internal const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val KEY_LAST_CHECK = "bank_auto_sync_at"
    private const val KEY_LAST_HASH = "bank_auto_sync_hash"
    private const val KEY_ATTEMPT = "bank_auto_sync_attempt"
    private const val KEY_FAILURES = "bank_auto_sync_failures"
    private const val KEY_VALIDATORS = "bank_auto_sync_validators"
    private val URLS = listOf(
        "https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/data/lop2-vietnam.json",
        "https://raw.githubusercontent.com/drhuutrung91-art/StudyOnTV-vi/main/data/lop2-vietnam.json"
    )
    private val worker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "sotv-bank-sync").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)
    private var retry: ScheduledFuture<*>? = null

    internal fun retryDelay(failures: Int): Long =
        (60_000L * (1L shl (failures - 1).coerceIn(0, 5))).coerceAtMost(30L * 60_000L)

    internal fun shouldSync(localOnly: Boolean, nowMs: Long, lastCheckMs: Long, lastAttemptMs: Long = 0, failures: Int = 0): Boolean {
        if (localOnly) return false
        if (failures > 0) return lastAttemptMs <= 0 || nowMs < lastAttemptMs || nowMs - lastAttemptMs >= retryDelay(failures)
        return lastCheckMs <= 0 || nowMs < lastCheckMs || nowMs - lastCheckMs >= CHECK_INTERVAL_MS
    }

    internal fun hasBankChanged(newHash: String, savedHash: String): Boolean = newHash.isNotEmpty() && newHash != savedHash

    internal fun parseBankItems(rawJson: String): JSONArray? = try {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("items")
    } catch (_: Exception) { null }

    internal fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun syncIfNeeded(context: Context?) {
        val ctx = context?.applicationContext ?: return
        if (LocalOnlyGuard.enabled || !running.compareAndSet(false, true)) return
        worker.execute {
            try {
                val store = DeviceRuntime.store
                val now = System.currentTimeMillis()
                val hash = store.get(KEY_LAST_HASH)
                val lastCheck = if (hash.isEmpty()) 0L else store.get(KEY_LAST_CHECK, "0").toLongOrNull() ?: 0L
                val attempt = store.get(KEY_ATTEMPT, "0").toLongOrNull() ?: 0L
                val failures = store.get(KEY_FAILURES, "0").toIntOrNull()?.coerceIn(0, 30) ?: 0
                if (!shouldSync(false, now, lastCheck, attempt, failures)) {
                    if (failures > 0 && retry?.isDone != false) scheduleRetry(ctx, retryDelay(failures) - (now - attempt).coerceAtLeast(0))
                    return@execute
                }
                retry?.cancel(false)
                store.set(KEY_ATTEMPT, now.toString())
                try {
                    val validators = try { JSONObject(store.get(KEY_VALIDATORS, "{}")) } catch (_: Exception) { JSONObject() }
                    val result = fetchFirstAvailable(validators, hash)
                    val raw = result.raw
                    val nextHash = raw?.let(::sha256) ?: hash
                    // 一次事务提交题库、验证头和成功时间；导入失败时不缓存错误内容的 ETag。
                    synchronized(DeviceRuntime.learning) {
                        val db = store.writableDatabase
                        db.beginTransaction()
                        try {
                            if (raw != null && hasBankChanged(nextHash, hash)) {
                                val items = parseBankItems(raw) ?: throw IOException("Bộ đề không phải JSON hợp lệ")
                                require(items.length() in 1..50000) { "Bộ đề trống hoặc quá lớn" }
                                val bundled = ctx.assets.open("questions.json").use { JSONArray(it.readBytes().toString(Charsets.UTF_8)) }
                                store.importOfficialQuestions(OfficialQuestionBank.normalize(items, bundled))
                                Diag.info("BankSync", "Đã cập nhật kho đề online (${items.length()} câu)")
                            }
                            validators.put(result.url, JSONObject().put("etag", result.etag).put("modified", result.modified).put("hash", nextHash))
                            store.set(KEY_VALIDATORS, validators.toString())
                            store.set(KEY_LAST_HASH, nextHash)
                            store.set(KEY_LAST_CHECK, System.currentTimeMillis().toString())
                            store.set(KEY_FAILURES, "0")
                            db.setTransactionSuccessful()
                        } finally { db.endTransaction() }
                    }
                } catch (e: Exception) {
                    val nextFailures = (failures + 1).coerceAtMost(30)
                    store.set(KEY_FAILURES, nextFailures.toString())
                    scheduleRetry(ctx, retryDelay(nextFailures))
                    Diag.warn("BankSync", "Kiểm tra kho đề thất bại: ${e.message}")
                }
            } catch (e: Exception) {
                Diag.warn("BankSync", "Không thể kiểm tra kho đề: ${e.message}")
            } finally { running.set(false) }
        }
    }

    private fun scheduleRetry(context: Context, delayMs: Long) {
        retry?.cancel(false)
        retry = worker.schedule({ syncIfNeeded(context) }, delayMs.coerceAtLeast(1_000), TimeUnit.MILLISECONDS)
    }

    internal data class FetchResult(val url: String, val raw: String?, val etag: String, val modified: String)

    internal fun fetchFirstAvailable(validators: JSONObject, importedHash: String, urls: List<String> = URLS): FetchResult {
        for (urlStr in urls) {
            try {
                val cached = validators.optJSONObject(urlStr)
                // 验证头只代表该镜像上次实际导入的内容，不能拿另一个镜像的 hash 接受 304。
                val conditional = importedHash.isNotEmpty() && cached?.optString("hash") == importedHash &&
                    (cached.optString("etag").isNotEmpty() || cached.optString("modified").isNotEmpty())
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000; readTimeout = 8_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "StudyOnTV-vi")
                    setRequestProperty("Accept", "application/json")
                    if (conditional) {
                        cached?.optString("etag")?.takeIf { it.isNotEmpty() }?.let { setRequestProperty("If-None-Match", it) }
                        cached?.optString("modified")?.takeIf { it.isNotEmpty() }?.let { setRequestProperty("If-Modified-Since", it) }
                    }
                }
                try {
                    if (conn.responseCode == 304 && conditional) {
                        return FetchResult(urlStr, null, cached.optString("etag"), cached.optString("modified"))
                    }
                    if (conn.responseCode !in 200..299) continue
                    val raw = conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (out.size() + n > 10_000_000) throw IOException("Bộ đề quá lớn")
                            out.write(buf, 0, n)
                        }
                        out.toString("UTF-8")
                    }
                    // CDN lỗi nội dung vẫn được thử lại qua nguồn gốc.
                    if (parseBankItems(raw)?.length()?.let { it > 0 } != true) continue
                    return FetchResult(urlStr, raw, conn.getHeaderField("ETag").orEmpty(), conn.getHeaderField("Last-Modified").orEmpty())
                } finally { conn.disconnect() }
            } catch (_: Exception) { }
        }
        throw IOException("Không tải được kho đề từ các nguồn")
    }
}

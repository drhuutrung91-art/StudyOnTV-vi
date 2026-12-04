package com.studyontv.tv

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dịch vụ đẩy báo cáo học tập hằng ngày qua Webhook (tùy chọn):
 * phụ trách cấu hình ẩn thông tin cục bộ, tổng hợp tình hình học trong ngày của nhiều trẻ, gửi HTTP, đẩy thử nghiệm và lập lịch nền chống gửi trùng.
 */
object DailyReportWebhook {
    private val worker = Executors.newSingleThreadExecutor()
    private val sending = AtomicBoolean(false)
    private const val CHECK_INTERVAL_MS = 60_000L
    private val RETRY_DELAYS_MS = longArrayOf(5 * 60_000L, 15 * 60_000L, 45 * 60_000L)

    @Volatile private var lastTickAt = 0L
    @Volatile private var retryDay = ""
    @Volatile private var retryCount = 0
    @Volatile private var nextRetryAt = 0L

    internal fun detectChannel(rawUrl: String): String = DailyReportFormatter.detectChannel(rawUrl)
    internal fun validateUrl(raw: String, localOnly: Boolean = LocalOnlyGuard.enabled): URL =
        DailyReportFormatter.validateUrl(raw, localOnly)
    internal fun maskUrl(raw: String): String = DailyReportFormatter.maskUrl(raw)
    internal fun signDingTalkUrl(rawUrl: String, secret: String, timestampMs: Long): String =
        DailyReportFormatter.signDingTalkUrl(rawUrl, secret, timestampMs)
    @JvmOverloads
    internal fun buildPayload(channel: String, report: DailyReportFormatter.ReportData, secret: String = ""): JSONObject =
        DailyReportFormatter.buildPayload(channel, report, secret)
    internal fun verifyProviderResponse(channel: String, httpCode: Int, responseBody: String): String? =
        DailyReportFormatter.verifyProviderResponse(channel, httpCode, responseBody)
    internal fun shouldTriggerScheduledPush(
        enabled: Boolean, hasUrl: Boolean, nowHour: Int, nowMinute: Int,
        targetHour: Int, targetMinute: Int, todayKey: String, lastSentDay: String,
        retryDay: String, retryCount: Int, nowElapsed: Long, nextRetryAt: Long
    ): Boolean = DailyReportFormatter.shouldTriggerScheduledPush(
        enabled, hasUrl, nowHour, nowMinute, targetHour, targetMinute,
        todayKey, lastSentDay, retryDay, retryCount, nowElapsed, nextRetryAt
    )

    private fun rawSettings(store: LocalStore): JSONObject {
        val base = JSONObject()
            .put("enabled", false).put("channel", "auto").put("url", "").put("secret", "")
            .put("hour", 21).put("minute", 0).put("skipIfIdle", false)
        val saved = try { JSONObject(store.get("daily_report_settings", "{}")) } catch (_: Exception) { JSONObject() }
        saved.keys().forEach { base.put(it, saved.get(it)) }
        return base
    }

    private fun statusOf(store: LocalStore): JSONObject =
        try { JSONObject(store.get("daily_report_status", "{}")) } catch (_: Exception) { JSONObject() }

    /** Trả ra thiết lập đã che thông tin: không cấp url và secret dạng văn bản thuần, chỉ trả hasUrl / urlHint / hasSecret. */
    fun settings(store: LocalStore): JSONObject {
        val raw = rawSettings(store)
        val url = raw.optString("url").trim()
        val channel = raw.optString("channel", "auto").ifBlank { "auto" }
        return JSONObject()
            .put("enabled", raw.optBoolean("enabled", false))
            .put("channel", channel)
            .put("detectedChannel", if (url.isNotEmpty()) DailyReportFormatter.resolveChannel(channel, url) else "")
            .put("hasUrl", url.isNotEmpty())
            .put("urlHint", DailyReportFormatter.maskUrl(url))
            .put("hasSecret", raw.optString("secret").trim().isNotEmpty())
            .put("hour", raw.optInt("hour", 21).coerceIn(0, 23))
            .put("minute", raw.optInt("minute", 0).coerceIn(0, 59))
            .put("skipIfIdle", raw.optBoolean("skipIfIdle", false))
            .put("status", statusOf(store))
    }

    @Synchronized
    fun save(store: LocalStore, input: JSONObject): JSONObject {
        val next = rawSettings(store)
        if (input.has("enabled")) next.put("enabled", input.optBoolean("enabled", false))
        if (input.has("channel")) {
            val ch = input.optString("channel", "auto").trim().lowercase(Locale.US)
            require(ch in DailyReportFormatter.CHANNELS) { "Kênh đẩy thông báo không được hỗ trợ" }
            next.put("channel", ch)
        }
        if (input.has("hour")) {
            val h = input.optInt("hour", -1)
            require(h in 0..23) { "Giờ đẩy thông báo cần nằm trong khoảng 0–23" }
            next.put("hour", h)
        }
        if (input.has("minute")) {
            val m = input.optInt("minute", -1)
            require(m in 0..59) { "Phút đẩy thông báo cần nằm trong khoảng 0–59" }
            next.put("minute", m)
        }
        if (input.has("skipIfIdle")) next.put("skipIfIdle", input.optBoolean("skipIfIdle", false))
        if (input.optBoolean("clearUrl")) next.put("url", "")
        if (input.optString("url").isNotBlank()) {
            next.put("url", DailyReportFormatter.validateUrl(input.getString("url")).toString())
        }
        if (input.optBoolean("clearSecret")) next.put("secret", "")
        if (input.optString("secret").isNotBlank()) {
            val sec = input.getString("secret").trim()
            require(sec.length <= 256) { "Khóa ký bảo mật quá dài" }
            next.put("secret", sec)
        }
        val finalUrl = next.optString("url").trim()
        if (next.optBoolean("enabled")) {
            require(finalUrl.isNotEmpty()) { "Vui lòng nhập địa chỉ Webhook trước khi bật đẩy báo cáo hàng ngày" }
            DailyReportFormatter.validateUrl(finalUrl)
        }
        store.set("daily_report_settings", next.toString())
        retryDay = ""; retryCount = 0; nextRetryAt = 0L
        val host = if (finalUrl.isNotEmpty()) try { URL(finalUrl).host } catch (_: Exception) { "" } else ""
        Diag.info(
            "DailyReport",
            "settings saved enabled=${next.optBoolean("enabled")} channel=${next.optString("channel")} host=$host time=${next.optInt("hour")}:${"%02d".format(Locale.US, next.optInt("minute"))}"
        )
        return settings(store)
    }

    internal fun buildReport(context: Context, store: LocalStore): DailyReportFormatter.ReportData {
        val cal = store.calendarFor(store.activeChild())
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cal.timeZone }.format(Date(cal.timeInMillis))
        val deviceName = Prefs.deviceName(context)
        val childrenArr = store.children()
        val snapshots = ArrayList<DailyReportFormatter.ChildSnapshot>()
        for (i in 0 until childrenArr.length()) {
            val c = childrenArr.optJSONObject(i) ?: continue
            val cid = c.optString("id")
            val name = c.optString("name").ifBlank { "Bé ${i + 1}" }
            val start = store.startOfToday(cid)
            val stats = store.statsFor(start, store.nextDayStart(start, cid), cid)
            val summary = store.studySummary(cid)
            val cfg = store.config(cid)
            val limit = if (cfg.optBoolean("supervisionEnabled", true) && cfg.optBoolean("dailyLimitEnabled", true)) {
                cfg.optInt("dailyMinutes", 40)
            } else 0
            snapshots.add(
                DailyReportFormatter.ChildSnapshot(
                    name = name,
                    answered = stats.optInt("answered"),
                    correct = stats.optInt("correct"),
                    accuracy = stats.optInt("accuracy"),
                    rounds = store.roundsDoneTodayFor(cid),
                    watchMinutes = stats.optDouble("usedMinutes", 0.0),
                    dailyLimitMinutes = limit,
                    wrongCount = summary.optInt("wrongCount"),
                    dueCount = summary.optInt("dueCount"),
                    streakDays = summary.optInt("streakDays"),
                    pendingReviews = store.reviews("pending", cid).length()
                )
            )
        }
        return DailyReportFormatter.ReportData(date = dateStr, device = deviceName, children = snapshots)
    }

    private fun postJson(targetUrl: String, channel: String, payload: JSONObject) {
        LocalOnlyGuard.requireLocalUrl(targetUrl, "dịch vụ đẩy báo cáo học tập hàng ngày")
        val parsed = URL(targetUrl)
        val conn = (if (LocalOnlyGuard.isLocalHost(parsed.host)) {
            parsed.openConnection(Proxy.NO_PROXY)
        } else {
            parsed.openConnection()
        }) as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("User-Agent", "StudyOnTV")
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var n: Int
                while (input.read(buf).also { n = it } >= 0 && out.size() < 65_536) out.write(buf, 0, n)
                String(out.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
            DailyReportFormatter.verifyProviderResponse(channel, code, body)?.let { throw IllegalStateException(it) }
        } finally {
            conn.disconnect()
        }
    }

    /** Phụ huynh bấm thủ công "Gửi báo cáo hôm nay ngay"; hỗ trợ gửi thử tạm thời với địa chỉ nháp và kênh chưa lưu. */
    fun sendTest(context: Context, store: LocalStore, draft: JSONObject): JSONObject {
        try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
        val saved = rawSettings(store)
        val urlStr = if (draft.optBoolean("clearUrl")) draft.optString("url").trim()
        else draft.optString("url").trim().ifEmpty { saved.optString("url").trim() }
        require(urlStr.isNotEmpty()) { "Vui lòng nhập địa chỉ Webhook trước" }
        val validated = DailyReportFormatter.validateUrl(urlStr)
        val channel = DailyReportFormatter.resolveChannel(
            draft.optString("channel").ifBlank { saved.optString("channel", "auto") },
            validated.toString()
        )
        val secret = if (draft.optBoolean("clearSecret")) ""
        else draft.optString("secret").trim().ifEmpty { saved.optString("secret").trim() }
        val report = buildReport(context, store)
        val target = if (channel == "dingtalk") {
            DailyReportFormatter.signDingTalkUrl(validated.toString(), secret, System.currentTimeMillis())
        } else validated.toString()
        val effectiveSecret = if (channel == "telegram") {
            DailyReportFormatter.extractTelegramChatId(validated.toString(), secret).also {
                require(it.isNotEmpty()) { "Vui lòng nhập Telegram Chat ID" }
            }
        } else secret
        val payload = DailyReportFormatter.buildPayload(channel, report, effectiveSecret)
        return try {
            postJson(target, channel, payload)
            Diag.info("DailyReport", "test ok channel=$channel host=${validated.host}")
            JSONObject()
                .put("ok", true)
                .put("channel", channel)
                .put("message", "Đã đẩy báo cáo học tập hôm nay")
                .put("preview", DailyReportFormatter.renderText(report, markdown = false))
        } catch (e: Exception) {
            val msg = (e.message ?: e.javaClass.simpleName).take(160)
            Diag.warn("DailyReport", "test failed channel=$channel host=${validated.host} detail=$msg")
            JSONObject().put("ok", false).put("channel", channel).put("message", msg)
        }
    }

    /** Đầu vào nhịp kiểm tra nền (kiểm tra tối đa mỗi phút một lần): khi đến giờ và hôm nay chưa gửi thì gửi bất đồng bộ trên đơn luồng. */
    fun tick(context: Context, store: LocalStore) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (lastTickAt > 0L && nowElapsed - lastTickAt < CHECK_INTERVAL_MS) return
        lastTickAt = nowElapsed
        val raw = rawSettings(store)
        val enabled = raw.optBoolean("enabled", false)
        val urlStr = raw.optString("url").trim()
        if (!enabled || urlStr.isEmpty()) return
        val cal = store.calendarFor(store.activeChild())
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cal.timeZone }.format(Date(cal.timeInMillis))
        val status = statusOf(store)
        val shouldSend = shouldTriggerScheduledPush(
            enabled = enabled,
            hasUrl = urlStr.isNotEmpty(),
            nowHour = cal.get(Calendar.HOUR_OF_DAY),
            nowMinute = cal.get(Calendar.MINUTE),
            targetHour = raw.optInt("hour", 21).coerceIn(0, 23),
            targetMinute = raw.optInt("minute", 0).coerceIn(0, 59),
            todayKey = todayKey,
            lastSentDay = status.optString("lastSentDay"),
            retryDay = retryDay,
            retryCount = retryCount,
            nowElapsed = nowElapsed,
            nextRetryAt = nextRetryAt
        )
        if (!shouldSend || !sending.compareAndSet(false, true)) return
        worker.execute {
            try {
                try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
                val report = buildReport(context, store)
                if (raw.optBoolean("skipIfIdle", false) && !report.hasActivity) {
                    store.set(
                        "daily_report_status",
                        JSONObject()
                            .put("lastSentDay", todayKey)
                            .put("lastAttemptAt", System.currentTimeMillis())
                            .put("ok", true).put("skipped", true)
                            .put("message", "Hôm nay chưa có lịch sử học tập và xem, đã bỏ qua theo cài đặt")
                            .toString()
                    )
                    Diag.info("DailyReport", "scheduled skipped (idle) day=$todayKey")
                    return@execute
                }
                val validated = DailyReportFormatter.validateUrl(urlStr)
                val channel = DailyReportFormatter.resolveChannel(raw.optString("channel", "auto"), validated.toString())
                val secret = raw.optString("secret").trim()
                val target = if (channel == "dingtalk") {
                    DailyReportFormatter.signDingTalkUrl(validated.toString(), secret, System.currentTimeMillis())
                } else validated.toString()
                val effectiveSecret = if (channel == "telegram") {
                    DailyReportFormatter.extractTelegramChatId(validated.toString(), secret).also {
                        require(it.isNotEmpty()) { "Thiếu Telegram Chat ID" }
                    }
                } else secret
                postJson(target, channel, DailyReportFormatter.buildPayload(channel, report, effectiveSecret))
                retryDay = ""; retryCount = 0; nextRetryAt = 0L
                store.set(
                    "daily_report_status",
                    JSONObject()
                        .put("lastSentDay", todayKey)
                        .put("lastAttemptAt", System.currentTimeMillis())
                        .put("ok", true).put("channel", channel)
                        .put("message", "Đã đẩy báo cáo học tập ngày $todayKey")
                        .toString()
                )
                Diag.info("DailyReport", "scheduled ok day=$todayKey channel=$channel host=${validated.host}")
            } catch (e: Exception) {
                val msg = (e.message ?: e.javaClass.simpleName).take(160)
                if (retryDay != todayKey) { retryDay = todayKey; retryCount = 0 }
                val delay = RETRY_DELAYS_MS[retryCount.coerceAtMost(RETRY_DELAYS_MS.lastIndex)]
                retryCount++
                nextRetryAt = SystemClock.elapsedRealtime() + delay
                val prevSent = statusOf(store).optString("lastSentDay")
                store.set(
                    "daily_report_status",
                    JSONObject()
                        .put("lastSentDay", prevSent)
                        .put("lastAttemptAt", System.currentTimeMillis())
                        .put("ok", false).put("message", msg)
                        .toString()
                )
                Diag.warn("DailyReport", "scheduled failed day=$todayKey retry=$retryCount detail=$msg")
            } finally {
                sending.set(false)
            }
        }
    }
}

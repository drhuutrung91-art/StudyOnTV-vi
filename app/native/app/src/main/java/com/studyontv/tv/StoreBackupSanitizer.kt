package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal fun isEphemeralKvKeyImpl(key: String): Boolean {
    val base = if (key.startsWith("child:")) key.substringAfterLast(':') else key
    return base in LocalStore.EPHEMERAL_KV_KEYS
}

internal fun normalizeSyncScopesImpl(scopes: Collection<String>): Set<String> =
    scopes.mapTo(LinkedHashSet()) { it.trim().lowercase(Locale.US) }.filterTo(LinkedHashSet()) { it in LocalStore.SYNC_SCOPES }

/** Chỉ cho phép đồng bộ quy tắc kế hoạch học tập (`config` và `child:<id>:config`), nghiêm cấm đồng bộ bộ đếm thời gian chạy cục bộ, mật khẩu hoặc tên thiết bị. */
internal fun isConfigSyncKvKeyImpl(key: String): Boolean {
    if (key == "config") return true
    if (key.startsWith("child:") && key.endsWith(":config")) {
        val childId = key.removePrefix("child:").removeSuffix(":config")
        return childId.isNotEmpty() && LocalStore.isValidChildId(childId)
    }
    return false
}

/**
 * Hàm thuần túy: cắt gọn chính xác payload đồng bộ từ đối tượng sao lưu/nguồn theo whitelist `scopes`.
 */
internal fun buildScopedSyncPayloadImpl(source: JSONObject, scopes: Set<String>): JSONObject {
    val validScopes = normalizeSyncScopesImpl(scopes)
    require(validScopes.isNotEmpty()) { "Vui lòng chọn ít nhất một mục cần đồng bộ" }
    val out = JSONObject()
        .put("format", "studyontv-backup")
        .put("version", source.optInt("version", 1))
        .put("exportedAt", source.optLong("exportedAt", System.currentTimeMillis()))
        .put("appVersion", source.optString("appVersion", BuildConfig.VERSION_NAME))
        .put("scopes", JSONArray(validScopes.sorted()))
        .put("includeQuestions", "questions" in validScopes)
    if ("config" in validScopes) {
        source.optJSONArray("children")?.let { out.put("children", it) }
        val filteredKv = JSONObject()
        source.optJSONObject("kv")?.let { kv ->
            val keys = kv.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (isConfigSyncKvKeyImpl(k)) {
                    filteredKv.put(k, kv.optString(k, ""))
                }
            }
        }
        out.put("kv", filteredKv)
    }
    if ("questions" in validScopes) {
        out.put("questions", source.optJSONArray("questions") ?: JSONArray())
    }
    if ("speech" in validScopes) {
        source.optJSONObject("speech")?.let { out.put("speech", it) }
    }
    if ("grading" in validScopes) {
        source.optJSONObject("grading")?.let { out.put("grading", it) }
    }
    return out
}

/** Làm sạch từng mục kv sao lưu ở chế độ EU Local-Only (loại bỏ video cộng đồng công cộng trong config và nguồn công cộng trong bank_market_sources). */
internal fun sanitizeKvValueForLocalOnlyImpl(key: String, value: String, localOnly: Boolean): String {
    if (!localOnly) return value
    val base = if (key.startsWith("child:")) key.substringAfterLast(':') else key
    return when (base) {
        "config" -> try {
            val cfg = JSONObject(value)
            val videos = cfg.optJSONArray("educationalVideos")
            if (videos != null) {
                val kept = JSONArray()
                for (i in 0 until videos.length()) {
                    val raw = videos.optString(i).trim()
                    if (raw.isNotEmpty() && LocalOnlyGuard.isLocalUrl(raw)) kept.put(raw)
                }
                cfg.put("educationalVideos", kept)
                if (kept.length() == 0 && cfg.optString("learningContent", "quiz") != "quiz") {
                    cfg.put("learningContent", "quiz")
                }
            }
            cfg.toString()
        } catch (_: Exception) { value }
        "bank_market_sources" -> try {
            val arr = JSONArray(value)
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val url = item.optString("url").trim()
                if (url.isNotEmpty() && LocalOnlyGuard.isLocalUrl(url)) kept.put(item)
            }
            kept.toString()
        } catch (_: Exception) { value }
        "bank_automation" -> try {
            sanitizeBankAutomationForLocalOnlyImpl(JSONObject(value), localOnly).toString()
        } catch (_: Exception) { value }
        "daily_report_settings" -> try {
            val obj = JSONObject(value)
            val url = obj.optString("url").trim()
            if (url.isNotEmpty() && !LocalOnlyGuard.isLocalUrl(url)) {
                obj.put("enabled", false).put("url", "").put("secret", "")
            }
            obj.toString()
        } catch (_: Exception) { value }
        else -> value
    }
}

/** Làm sạch các nguồn ngân hàng đề từ xa công cộng trong bankAutomation.sources của bản sao lưu ở chế độ EU Local-Only. */
internal fun sanitizeBankAutomationForLocalOnlyImpl(raw: JSONObject, localOnly: Boolean): JSONObject {
    val next = JSONObject(raw.toString())
    next.remove("running")
    next.remove("status")
    if (!localOnly) return next
    val sources = next.optJSONArray("sources")
    if (sources != null) {
        val kept = JSONArray()
        for (i in 0 until sources.length()) {
            val item = sources.optJSONObject(i) ?: continue
            val url = item.optString("url").trim()
            if (url.isNotEmpty() && LocalOnlyGuard.isLocalUrl(url)) kept.put(item)
        }
        next.put("sources", kept)
    }
    return next
}

package com.studyontv.tv

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** 官方题库使用持久 ID；旧版无 ID 的远程文件也能映射回随 APK 发布的同一道题。 */
internal object OfficialQuestionBank {
    fun fingerprint(item: JSONObject): String {
        val type = item.optString("type", "single")
        val fields = JSONArray()
            .put(item.optString("bank", "Bộ đề mặc định").trim())
            .put(item.optString("subject", "Kiến thức chung"))
            .put(item.optString("level"))
            .put(type).put(item.optString("q").trim())
            .put(if (type == "boolean") JSONArray(listOf("Đúng", "Sai")) else item.optJSONArray("a") ?: JSONArray())
            .put(if (type in listOf("text", "subjective", "multiple")) -1 else item.optInt("k", -1))
            .put(item.optJSONArray("correctIndices") ?: JSONArray())
            .put(item.optJSONArray("answers") ?: JSONArray())
            .put(item.optInt("difficulty", 2)).put(item.optString("tip"))
        for (key in listOf("modelAnswer", "rubric", "language", "image", "audio", "listen")) fields.put(item.optString(key))
        for (key in listOf("images", "optionImages")) fields.put(item.optJSONArray(key) ?: JSONArray())
        if (item.optString("listen").isNotEmpty()) {
            fields.put(item.optInt("listenTimes", 5)).put(item.optBoolean("listenRequired", false))
                .put(item.optDouble("listenRate", -1.0))
        }
        return MessageDigest.getInstance("SHA-256").digest(fields.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun normalize(items: JSONArray, bundled: JSONArray = JSONArray()): JSONArray {
        val known = HashMap<String, String>()
        for (i in 0 until bundled.length()) {
            val q = bundled.getJSONObject(i)
            if (q.optString("id").isNotBlank()) known[fingerprint(q)] = q.getString("id")
        }
        val ids = HashSet<String>()
        return JSONArray().also { out ->
            for (i in 0 until items.length()) {
                val q = JSONObject(items.getJSONObject(i).toString())
                val signature = fingerprint(q)
                val id = q.optString("id").ifBlank { known[signature] ?: "vn_lop2_${signature.take(24)}" }
                require(ids.add(id)) { "Bộ đề chứa mã câu hỏi trùng lặp" }
                out.put(q.put("id", id))
            }
        }
    }

    /** 仅改引用字段；题干、作答及选项即使恰好等于旧 ID，也必须保持原文。 */
    fun rewriteReferences(value: Any?, aliases: Map<String, String>, idArray: Boolean = true): Boolean {
        var changed = false
        when (value) {
            is JSONObject -> {
                val keys = value.keys().asSequence().toList()
                for (key in keys) {
                    val old = value.opt(key)
                    if (old is String && key in setOf("id", "qid", "questionId") && old in aliases) {
                        value.put(key, aliases.getValue(old)); changed = true
                    } else if (rewriteReferences(old, aliases, key in setOf("ratedIds", "ratedCorrectIds", "presentedIds"))) changed = true
                }
            }
            is JSONArray -> for (i in 0 until value.length()) {
                val old = value.opt(i)
                if (idArray && old is String && old in aliases) {
                    value.put(i, aliases.getValue(old)); changed = true
                } else if (rewriteReferences(old, aliases, false)) changed = true
            }
        }
        return changed
    }
}

/** 启动时修复旧 UUID 副本；仅合并与官方原题完全一致的记录，保留家长修改过的题目。 */
internal fun LocalStore.reconcileOfficialQuestionIds(items: JSONArray) {
    val official = (0 until items.length()).associate { i ->
        val q = items.getJSONObject(i)
        OfficialQuestionBank.fingerprint(q) to q.getString("id")
    }
    val aliases = LinkedHashMap<String, String>()
    val db = writableDatabase
    db.beginTransaction()
    try {
        val rows = ArrayList<JSONObject>()
        db.rawQuery("SELECT * FROM questions WHERE id LIKE 'q_%'", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("id"))
                if (!id.matches(Regex("q_[0-9a-fA-F-]{36}"))) continue
                val q = JSONObject(c.getString(c.getColumnIndexOrThrow("details")) ?: "{}")
                for ((column, key) in listOf("stem" to "q", "subject" to "subject", "level" to "level", "bank" to "bank", "type" to "type", "tip" to "tip")) {
                    q.put(key, c.getString(c.getColumnIndexOrThrow(column)) ?: "")
                }
                q.put("a", JSONArray(c.getString(c.getColumnIndexOrThrow("options"))))
                    .put("k", c.getInt(c.getColumnIndexOrThrow("answer")))
                    .put("difficulty", c.getInt(c.getColumnIndexOrThrow("difficulty")))
                    .put("id", id).put("enabled", c.getInt(c.getColumnIndexOrThrow("enabled")) != 0)
                    .put("createdAt", c.getLong(c.getColumnIndexOrThrow("created_at")))
                val target = official[OfficialQuestionBank.fingerprint(q)] ?: continue
                aliases[id] = target
                rows.add(q)
            }
        }
        for (q in rows) {
            val old = q.getString("id")
            val target = aliases.getValue(old)
            val existing = db.rawQuery("SELECT enabled,created_at FROM questions WHERE id=?", arrayOf(target)).use {
                if (it.moveToFirst()) it.getInt(0) to it.getLong(1) else null
            }
            if (existing == null) {
                db.update("questions", ContentValues().apply {
                    put("id", target); put("details", q.put("id", target).toString())
                }, "id=?", arrayOf(old))
            } else {
                // 任一副本被停用时保持停用，不能通过后台同步绕过家长设置。
                db.update("questions", ContentValues().apply {
                    put("enabled", if (existing.first != 0 && q.optBoolean("enabled", true)) 1 else 0)
                    put("created_at", minOf(existing.second, q.optLong("createdAt")))
                }, "id=?", arrayOf(target))
                db.delete("questions", "id=?", arrayOf(old))
            }
            mergeOfficialQuestionHistory(db, old, target)
        }
        if (aliases.isNotEmpty()) {
            rewriteStoredQuestionReferences(db, "kv", "k", "v", "", aliases)
            rewriteStoredQuestionReferences(db, "reviews", "id", "payload", "", aliases)
            rewriteStoredQuestionReferences(db, "events", "id", "payload", "WHERE type IN ('answer','flashcard')", aliases)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

private fun mergeOfficialQuestionHistory(db: SQLiteDatabase, old: String, target: String) {
    val stats = ArrayList<ContentValues>()
    db.rawQuery("SELECT * FROM question_stats WHERE qid=?", arrayOf(old)).use { c ->
        while (c.moveToNext()) {
            val child = c.getString(c.getColumnIndexOrThrow("child"))
            val row = ContentValues().apply { put("qid", target); put("child", child) }
            for (key in listOf("presented", "answered", "correct", "last_at", "last_correct")) row.put(key, c.getLong(c.getColumnIndexOrThrow(key)))
            db.rawQuery("SELECT * FROM question_stats WHERE qid=? AND child=?", arrayOf(target, child)).use { previous ->
                if (previous.moveToFirst()) {
                    for (key in listOf("presented", "answered", "correct")) row.put(key, row.getAsLong(key) + previous.getLong(previous.getColumnIndexOrThrow(key)))
                    val at = previous.getLong(previous.getColumnIndexOrThrow("last_at"))
                    val correct = previous.getLong(previous.getColumnIndexOrThrow("last_correct"))
                    if (at > row.getAsLong("last_at") || (at == row.getAsLong("last_at") && correct == 0L)) {
                        row.put("last_at", at); row.put("last_correct", correct)
                    }
                }
            }
            stats.add(row)
        }
    }
    stats.forEach { check(db.insertWithOnConflict("question_stats", null, it, SQLiteDatabase.CONFLICT_REPLACE) != -1L) }
    db.delete("question_stats", "qid=?", arrayOf(old))
    // SM-2 的失败会重置 repetitions；保留最新一次状态，而不是盲目取最大 repetitions。
    val progress = ArrayList<ContentValues>()
    db.rawQuery("SELECT * FROM question_progress WHERE qid=?", arrayOf(old)).use { c ->
        while (c.moveToNext()) {
            val child = c.getString(c.getColumnIndexOrThrow("child"))
            val updated = c.getLong(c.getColumnIndexOrThrow("updated_at"))
            val previous = db.rawQuery("SELECT updated_at FROM question_progress WHERE qid=? AND child=?", arrayOf(target, child)).use {
                if (it.moveToFirst()) it.getLong(0) else Long.MIN_VALUE
            }
            if (updated < previous) continue
            progress.add(ContentValues().apply {
                put("qid", target); put("child", child)
                for (key in listOf("repetitions", "interval_days", "due_at", "updated_at")) put(key, c.getLong(c.getColumnIndexOrThrow(key)))
                put("ease", c.getDouble(c.getColumnIndexOrThrow("ease")))
            })
        }
    }
    progress.forEach { check(db.insertWithOnConflict("question_progress", null, it, SQLiteDatabase.CONFLICT_REPLACE) != -1L) }
    db.delete("question_progress", "qid=?", arrayOf(old))
}

private fun rewriteStoredQuestionReferences(db: SQLiteDatabase, table: String, key: String, column: String, where: String, aliases: Map<String, String>) {
    var lastRow = -1L
    while (true) {
        val rows = ArrayList<Pair<String, String>>()
        val condition = if (where.isEmpty()) "WHERE" else "$where AND"
        var scanned = 0
        db.rawQuery("SELECT rowid,$key,$column FROM $table $condition rowid>? ORDER BY rowid LIMIT 250", arrayOf(lastRow.toString())).use { c ->
            while (c.moveToNext()) {
                scanned++
                lastRow = c.getLong(0)
                val raw = c.getString(2) ?: continue
                val parsed = try {
                    when (raw.trim().firstOrNull()) { '{' -> JSONObject(raw); '[' -> JSONArray(raw); else -> null }
                } catch (_: Exception) { null } ?: continue
                val extraQueue = table == "kv" && (c.getString(1) == "extra_queue" || c.getString(1).endsWith(":extra_queue"))
                if (OfficialQuestionBank.rewriteReferences(parsed, aliases, idArray = extraQueue)) {
                    val rewritten = if (extraQueue) {
                        JSONArray(LocalStore.parseExtraQueue(parsed.toString())).toString()
                    } else parsed.toString()
                    rows.add(c.getString(1) to rewritten)
                }
            }
        }
        for ((id, raw) in rows) db.update(table, ContentValues().apply { put(column, raw) }, "$key=?", arrayOf(id))
        if (scanned < 250) break
    }
}

/** 官方更新保留停用标记和创建时间，重复导入同一个 ID 不重置学习历史。 */
internal fun LocalStore.importOfficialQuestions(items: JSONArray) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        for (i in 0 until items.length()) {
            val item = JSONObject(items.getJSONObject(i).toString())
            require(item.optString("id").isNotBlank())
            db.rawQuery("SELECT enabled,created_at FROM questions WHERE id=?", arrayOf(item.getString("id"))).use {
                if (it.moveToFirst()) item.put("enabled", it.getInt(0) != 0).put("createdAt", it.getLong(1))
            }
            upsertQuestion(item)
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

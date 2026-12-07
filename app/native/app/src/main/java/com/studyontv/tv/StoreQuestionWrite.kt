package com.studyontv.tv

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal fun LocalStore.upsertQuestionImpl(item: JSONObject): String {
    val stem = item.optString("q").trim()
    require(stem.isNotEmpty() && stem.length <= 10000) { "Vui lòng nhập nội dung câu hỏi" }
    val type = item.optString("type", "single")
    require(type in listOf("single", "multiple", "boolean", "text", "subjective")) { "Không hỗ trợ loại câu hỏi này" }
    val options = if (type == "boolean") JSONArray(listOf("Đúng", "Sai")) else item.optJSONArray("a") ?: JSONArray()
    val rawOptionImages = item.optJSONArray("optionImages")
    val normalizedOptionImages: JSONArray? = if (rawOptionImages != null) {
        require(rawOptionImages.length() <= 8) { "Số lượng ảnh đáp án không được vượt quá 8" }
        JSONArray().also { arr ->
            for (i in 0 until rawOptionImages.length()) {
                val img = rawOptionImages.optString(i).trim()
                arr.put(if (img.isEmpty()) "" else MediaStore.normalizeImageRef(mediaDir, img, label = "Hình minh họa đáp án ${'A' + i}"))
            }
        }
    } else null
    if (type != "text" && type != "subjective") {
        require(options.length() in 2..8) { "Cần có 2–8 đáp án" }
        for (i in 0 until options.length()) {
            val optImg = normalizedOptionImages?.optString(i).orEmpty()
            require(options.getString(i).isNotBlank() || optImg.isNotEmpty()) { "Đáp án không được để trống" }
        }
    }
    val indices = if (type == "multiple") item.optJSONArray("correctIndices") ?: JSONArray()
        else JSONArray().put(item.optInt("k", -1))
    if (type != "text" && type != "subjective") {
        require(indices.length() > 0) { "Vui lòng chọn đáp án đúng" }
        for (i in 0 until indices.length()) require(indices.getInt(i) in 0 until options.length()) { "Chỉ số đáp án vượt quá phạm vi lựa chọn" }
    } else if (type == "text") {
        val answers = item.optJSONArray("answers") ?: JSONArray()
        require(answers.length() > 0) { "Câu hỏi điền khuyết cần ít nhất một đáp án được chấp nhận" }
        for (i in 0 until answers.length()) require(answers.getString(i).isNotBlank()) { "Đáp án không được để trống" }
    }
    val difficulty = item.optInt("difficulty", 2)
    require(difficulty in 1..5) { "Độ khó phải từ 1–5 sao" }
    val id = item.optString("id").ifEmpty { "q_" + UUID.randomUUID().toString() }
    val details = JSONObject(item.toString()).put("type", type)
    details.remove("stats")
    if (normalizedOptionImages != null) details.put("optionImages", normalizedOptionImages) else details.remove("optionImages")
    val bank = item.optString("bank", "Bộ đề mặc định").trim()
    require(bank.isNotEmpty() && bank.length <= 64) { "Tên bộ đề cần dài 1–64 ký tự" }
    details.put("bank", bank)
    val rawImage = item.optString("image").trim()
    details.put("image", if (rawImage.isEmpty()) "" else MediaStore.normalizeImageRef(mediaDir, rawImage, label = "Hình ảnh"))
    val rawAudio = item.optString("audio").trim()
    require(rawAudio.isEmpty() || ((rawAudio.startsWith("https://") || rawAudio.startsWith("http://")) && rawAudio.length <= 2048)) { "Địa chỉ hình ảnh hoặc âm thanh không hợp lệ" }
    details.put("audio", rawAudio)
    // Câu hỏi nghe hiểu: trường listen chỉ giao cho phần đọc, không hiển thị trên màn hình, chỉ chọn một trong hai với địa chỉ âm thanh
    val listen = item.optString("listen").trim()
    require(listen.isEmpty() || listen.length <= 1000) { "Văn bản nghe hiểu không được vượt quá 1000 ký tự" }
    require(listen.isEmpty() || rawAudio.isEmpty()) { "Chỉ được chọn một trong hai: văn bản nghe hiểu hoặc địa chỉ âm thanh" }
    details.put("listen", listen)
    if (listen.isEmpty()) {
        details.remove("listenTimes"); details.remove("listenRequired"); details.remove("listenRate")
    } else {
        details.put("listenTimes", item.optInt("listenTimes", 5).coerceIn(1, 5))
        details.put("listenRequired", item.optBoolean("listenRequired", false))
        val listenRate = item.optDouble("listenRate", -1.0)
        if (listenRate.isFinite() && listenRate in 0.7..1.5) details.put("listenRate", listenRate) else details.remove("listenRate")
    }
    if (item.has("images")) {
        val rawImages = item.optJSONArray("images") ?: JSONArray()
        require(rawImages.length() <= 4) { "Mỗi câu hỏi hỗ trợ tối đa 4 hình minh họa" }
        val validImages = JSONArray()
        for (i in 0 until rawImages.length()) {
            val value = rawImages.optString(i).trim()
            if (value.isEmpty()) continue
            validImages.put(MediaStore.normalizeImageRef(mediaDir, value, label = "Hình minh họa thứ ${i + 1}"))
        }
        details.put("images", validImages)
        if (details.optString("image").isEmpty() && validImages.length() > 0) {
            details.put("image", validImages.getString(0))
        }
    }
    val language = item.optString("language", "")
    require(language in SpeechReader.LANGUAGES) { "Ngôn ngữ đọc/nhận dạng cần là tiếng Việt, tiếng Anh hoặc tiếng Trung; để trống nếu theo hệ thống" }
    details.put("language", language)
    val enabled = if (!item.has("enabled") || item.optBoolean("enabled", true)) 1 else 0
    val createdAt = item.optLong("createdAt", System.currentTimeMillis())
    val inserted = writableDatabase.insertWithOnConflict("questions", null, ContentValues().apply {
        put("id", id); put("subject", item.optString("subject", "Kiến thức chung"))
        put("level", item.optString("level", "")); put("difficulty", difficulty)
        put("stem", stem); put("options", options.toString()); put("answer", if (type == "text" || type == "subjective") 0 else indices.getInt(0))
        put("tip", item.optString("tip")); put("enabled", enabled); put("created_at", createdAt)
        put("details", details.toString())
        put("bank", bank); put("type", type)
    }, SQLiteDatabase.CONFLICT_REPLACE)
    check(inserted != -1L) { "Không lưu được câu hỏi, vui lòng kiểm tra dung lượng thiết bị" }
    return id
}

/** Chuẩn hóa để khử trùng lặp đề bài: bỏ qua khoảng trắng, dấu câu phổ biến và chữ hoa/thường nhằm tránh nhập trùng cùng một câu hỏi */
private fun stemKey(stem: String): String =
    stem.lowercase().replace(Regex("[\\s,.?!;:()\"'<>\uff0c\u3002\uff1f\uff01\u3001\uff1b\uff1a\uff08\uff09\u201c\u201d\u2018\u2019\u300a\u300b]"), "")

internal fun LocalStore.importQuestionsImpl(items: JSONArray, skipDuplicates: Boolean): JSONObject {
    require(items.length() in 1..50000) { "Mỗi lần nhập 1–50000 câu hỏi" }
    val db = writableDatabase
    val ids = HashSet<String>()
    val stems = HashSet<String>()
    if (skipDuplicates) {
        db.rawQuery("SELECT id, stem FROM questions", null).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getString(0))
                stems.add(stemKey(cursor.getString(1) ?: ""))
            }
        }
    }
    var added = 0
    db.beginTransaction()
    try {
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: throw IllegalArgumentException("Câu ${i + 1}: không phải là đối tượng câu hỏi hợp lệ")
            if (skipDuplicates) {
                val id = item.optString("id")
                val key = stemKey(item.optString("q"))
                val replaces = id.isNotEmpty() && id in ids
                if (!replaces && key.isNotEmpty() && !stems.add(key)) continue
                if (id.isNotEmpty()) ids.add(id)
            }
            try { upsertQuestion(item) } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Câu ${i + 1}: ${e.message}")
            }
            added++
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    return JSONObject().put("added", added).put("skipped", items.length() - added)
}

internal fun LocalStore.clearQuestionsImpl(): Int {
    val db = writableDatabase
    val deleted: Int
    db.beginTransaction()
    try {
        deleted = db.delete("questions", null, null)
        db.delete("question_progress", null, null)
        db.delete("question_stats", null, null)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    if (!db.inTransaction()) pruneMedia()
    return deleted
}

internal fun LocalStore.deleteQuestionsImpl(ids: List<String>): Int {
    if (ids.isEmpty()) return 0
    val db = writableDatabase
    var count = 0
    db.beginTransaction()
    try {
        ids.forEach {
            count += db.delete("questions", "id=?", arrayOf(it))
            db.delete("question_progress", "qid=?", arrayOf(it))
            db.delete("question_stats", "qid=?", arrayOf(it))
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    if (!db.inTransaction()) pruneMedia()
    return count
}

/** Xóa sạch mọi câu điền từ (text) và tự luận (subjective) còn sót lại trên thiết bị để chỉ giữ câu trắc nghiệm. */
internal fun LocalStore.deleteWrittenQuestionsImpl(): Int {
    val ids = ArrayList<String>()
    readableDatabase.rawQuery("SELECT id FROM questions WHERE type IN ('text','subjective')", null).use { c ->
        while (c.moveToNext()) ids.add(c.getString(0))
    }
    return deleteQuestionsImpl(ids)
}

internal fun LocalStore.setEnabledImpl(ids: List<String>, enabled: Boolean): Int {
    val db = writableDatabase; var count = 0
    db.beginTransaction()
    try {
        ids.forEach { id ->
            count += db.update("questions", ContentValues().apply { put("enabled", if (enabled) 1 else 0) }, "id=?", arrayOf(id))
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
    return count
}

internal fun LocalStore.saveReviewImpl(value: JSONObject) {
    writableDatabase.insertWithOnConflict("reviews", null, ContentValues().apply {
        put("id", value.getString("id")); put("nonce", value.getJSONObject("input").getString("nonce"))
        put("state", value.optString("state", "pending")); put("payload", value.toString()); put("ts", value.getLong("ts"))
    }, SQLiteDatabase.CONFLICT_REPLACE)
}

internal fun LocalStore.noteReviewImpl(value: JSONObject) {
    writableDatabase.update("reviews", ContentValues().apply { put("payload", value.toString()) },
        "id=? AND state='pending'", arrayOf(value.getString("id")))
}

internal fun LocalStore.reviewImpl(id: String): JSONObject? =
    readableDatabase.rawQuery("SELECT payload FROM reviews WHERE id=?", arrayOf(id)).use {
        if (it.moveToFirst()) JSONObject(it.getString(0)) else null
    }

internal fun LocalStore.reviewsImpl(state: String, child: String?): JSONArray {
    val out = JSONArray()
    val filter = if (state == "all") "" else "WHERE state=?"
    readableDatabase.rawQuery("SELECT payload FROM reviews $filter ORDER BY ts DESC LIMIT 200", if (state == "all") null else arrayOf(state)).use {
        while (it.moveToNext()) {
            val obj = JSONObject(it.getString(0))
            if (child == null || obj.optString("child", LocalStore.DEFAULT_CHILD) == child) out.put(obj)
        }
    }
    return out
}

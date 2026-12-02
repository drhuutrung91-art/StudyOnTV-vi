package com.studyontv.tv

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject

internal fun LocalStore.createStoreSchema(db: SQLiteDatabase) {
    // Ghi bank / type thành cột riêng để đánh index, details vẫn giữ câu hỏi đầy đủ (định dạng xuất không đổi)
    db.execSQL("CREATE TABLE questions(id TEXT PRIMARY KEY, subject TEXT, level TEXT, difficulty INTEGER, stem TEXT NOT NULL, options TEXT NOT NULL, answer INTEGER NOT NULL, tip TEXT, enabled INTEGER DEFAULT 1, created_at INTEGER, details TEXT, bank TEXT NOT NULL DEFAULT 'Bộ đề mặc định', type TEXT NOT NULL DEFAULT 'single')")
    createQuestionIndexes(db)
    db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)")
    db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, payload TEXT, ts INTEGER, child TEXT NOT NULL DEFAULT '')")
    db.execSQL("CREATE INDEX idx_events_ts ON events(ts)")
    createReviewsTable(db)
    createProgressTable(db)
    createQuestionStatsTable(db)
    createChildrenTable(db)
}

internal fun LocalStore.upgradeStoreSchema(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    if (oldVersion < 2) db.execSQL("ALTER TABLE questions ADD COLUMN details TEXT")
    if (oldVersion < 3) createReviewsTable(db)
    if (oldVersion < 4) createProgressTable(db)
    if (oldVersion < 5) compactUsage(db)
    if (oldVersion < 6) createQuestionStatsTable(db)
    if (oldVersion < 7) {
        // Nhiều trẻ (#132): lịch sử / thời lượng sử dụng / tiến độ Ebbinghaus đều tách biệt theo từng trẻ, bản ghi cũ quy về trẻ đầu tiên
        createChildrenTable(db)
        addColumn(db, "events", "child", "TEXT NOT NULL DEFAULT ''")
        migrateProgressForChildren(db)
    }
    // Kho câu sai (#136): ghi kết quả lần trả lời gần nhất của mỗi câu, -1 nghĩa là chưa từng trả lời
    if (oldVersion < 8) addColumn(db, "question_stats", "last_correct", "INTEGER NOT NULL DEFAULT -1")
    if (oldVersion < 9) {
        // SQLite trên Android 5-11 không hỗ trợ JSON_EXTRACT, việc điền bù dữ liệu phải phân tích details ở tầng Kotlin
        addColumn(db, "questions", "bank", "TEXT NOT NULL DEFAULT 'Bộ đề mặc định'")
        addColumn(db, "questions", "type", "TEXT NOT NULL DEFAULT 'single'")
        backfillQuestionColumns(db)
        createQuestionIndexes(db)
    }
    if (oldVersion < 10) {
        // Phiên bản 10: đổi question_stats sang khóa chính tổ hợp (qid, child) tách biệt theo trẻ, đồng thời tách media Base64 nhúng ra ngoài
        migrateQuestionStatsForChildren(db)
        migrateInlineMedia(db)
    }
    if (oldVersion < 11) {
        // Phiên bản 11 (ST-610): mật khẩu chuyển đổi riêng cho từng trẻ (hash SHA-256 có salt, mặc định chuỗi rỗng nghĩa là chưa đặt mật khẩu)
        addColumn(db, "children", "pin_hash", "TEXT NOT NULL DEFAULT ''")
        addColumn(db, "children", "pin_salt", "TEXT NOT NULL DEFAULT ''")
    }
}

internal fun createQuestionIndexes(db: SQLiteDatabase) {
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_bank ON questions(bank)")
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_type ON questions(type)")
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_enabled ON questions(enabled)")
}

/** Chép bank / type từ details trong cơ sở dữ liệu cũ sang các cột mới; đọc theo lô để tránh nạp hàng vạn câu hỏi vào bộ nhớ cùng lúc. */
internal fun backfillQuestionColumns(db: SQLiteDatabase) {
    val statement = db.compileStatement("UPDATE questions SET bank=?,type=? WHERE id=?")
    try {
        var last = -1L
        while (true) {
            val rows = ArrayList<Triple<String, String, String>>()
            db.rawQuery("SELECT rowid,id,details FROM questions WHERE rowid>? ORDER BY rowid LIMIT 500", arrayOf(last.toString())).use { c ->
                while (c.moveToNext()) {
                    last = c.getLong(0)
                    val details = try { JSONObject(c.getString(2)?.takeIf { it.isNotBlank() } ?: "{}") } catch (_: Exception) { JSONObject() }
                    rows.add(Triple(c.getString(1), details.optString("bank").ifBlank { "Bộ đề mặc định" }, details.optString("type").ifBlank { "single" }))
                }
            }
            if (rows.isEmpty()) break
            rows.forEach { (id, bank, type) ->
                statement.clearBindings()
                statement.bindString(1, bank)
                statement.bindString(2, type)
                statement.bindString(3, id)
                statement.executeUpdateDelete()
            }
        }
    } finally {
        statement.close()
    }
}

internal fun addColumn(db: SQLiteDatabase, table: String, column: String, type: String) {
    val columns = mutableSetOf<String>()
    db.rawQuery("PRAGMA table_info($table)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
    if (column !in columns) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
}

internal fun createChildrenTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS children(id TEXT PRIMARY KEY, name TEXT NOT NULL, created_at INTEGER NOT NULL, pin_hash TEXT NOT NULL DEFAULT '', pin_salt TEXT NOT NULL DEFAULT '')")
}

/** Bảng question_progress cũ lấy qid làm khóa chính; sau khi hỗ trợ nhiều trẻ phải đổi thành khóa chính tổ hợp (qid, child) */
internal fun migrateProgressForChildren(db: SQLiteDatabase) {
    val columns = mutableSetOf<String>()
    db.rawQuery("PRAGMA table_info(question_progress)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
    if ("child" in columns) return
    db.execSQL("ALTER TABLE question_progress RENAME TO question_progress_legacy")
    createProgressTable(db)
    db.execSQL("INSERT INTO question_progress(qid,child,repetitions,interval_days,ease,due_at,updated_at) " +
        "SELECT qid,'',repetitions,interval_days,ease,due_at,updated_at FROM question_progress_legacy")
    db.execSQL("DROP TABLE question_progress_legacy")
}

/** Bảng question_stats cũ dùng chung toàn máy; nâng cấp thành khóa chính tổ hợp (qid, child) và quy thống kê cũ về trẻ mặc định. */
internal fun migrateQuestionStatsForChildren(db: SQLiteDatabase) {
    val columns = mutableSetOf<String>()
    db.rawQuery("PRAGMA table_info(question_stats)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
    if (columns.isEmpty()) {
        createQuestionStatsTable(db)
        return
    }
    if ("child" in columns) return
    val lastCol = if ("last_correct" in columns) "last_correct" else "-1"
    db.execSQL("DROP TABLE IF EXISTS question_stats_legacy")
    db.execSQL("ALTER TABLE question_stats RENAME TO question_stats_legacy")
    createQuestionStatsTable(db)
    db.execSQL(
        "INSERT OR REPLACE INTO question_stats(qid,child,presented,answered,correct,last_at,last_correct) " +
            "SELECT qid,'',presented,answered,correct,last_at,$lastCol FROM question_stats_legacy"
    )
    db.execSQL("DROP TABLE question_stats_legacy")
}

/** Phiên bản cũ ghi một sự kiện usage mỗi giây; khi nâng cấp gộp thành một bản ghi mỗi giờ để giải quyết tình trạng giật lag khi tải (Issue #2). */
internal fun compactUsage(db: SQLiteDatabase) {
    val buckets = LinkedHashMap<Long, Long>()
    db.rawQuery("SELECT payload,ts FROM events WHERE type='usage'", null).use { c ->
        while (c.moveToNext()) {
            val ms = try { JSONObject(c.getString(0)).optLong("milliseconds") } catch (_: Exception) { 0L }
            val hour = c.getLong(1) / 3600000 * 3600000
            buckets[hour] = (buckets[hour] ?: 0L) + ms
        }
    }
    db.beginTransaction()
    try {
        db.execSQL("DELETE FROM events WHERE type='usage'")
        buckets.forEach { (hour, ms) ->
            if (ms > 0) db.execSQL("INSERT INTO events(type,payload,ts) VALUES(?,?,?)", arrayOf<Any>("usage", JSONObject().put("milliseconds", ms).toString(), hour))
        }
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

internal fun createQuestionStatsTable(db: SQLiteDatabase) {
    // IF NOT EXISTS đảm bảo không báo lỗi khi nâng cấp bị gián đoạn/chạy lại; last_correct=-1 nghĩa là chưa trả lời
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS question_stats(" +
            "qid TEXT NOT NULL, " +
            "child TEXT NOT NULL DEFAULT '', " +
            "presented INTEGER NOT NULL DEFAULT 0, " +
            "answered INTEGER NOT NULL DEFAULT 0, " +
            "correct INTEGER NOT NULL DEFAULT 0, " +
            "last_at INTEGER NOT NULL DEFAULT 0, " +
            "last_correct INTEGER NOT NULL DEFAULT -1, " +
            "PRIMARY KEY(qid, child))"
    )
}

internal fun createProgressTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS question_progress(qid TEXT NOT NULL, child TEXT NOT NULL DEFAULT '', repetitions INTEGER NOT NULL, interval_days INTEGER NOT NULL, ease REAL NOT NULL, due_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(qid, child))")
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_question_due ON question_progress(due_at)")
}

internal fun createReviewsTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE reviews(id TEXT PRIMARY KEY, nonce TEXT UNIQUE, state TEXT NOT NULL, payload TEXT NOT NULL, ts INTEGER NOT NULL)")
}

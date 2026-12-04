package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 使用独立 SQLite 库验证升级合并，包含两名孩子、暂停题目和事务回滚。 */
internal object OfficialBankRegression {
    fun run(context: Context) {
        val name = "official-bank-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val official = JSONObject("""{"id":"vn_lop2_001","type":"single","q":"1+1=?","a":["1","2"],"k":1,"difficulty":2,"tip":"Cộng hai số"}""")
            val items = JSONArray().put(official)
            store.importOfficialQuestions(items)
            val one = JSONObject(official.toString()).apply { remove("id"); put("createdAt", 100L) }
            val two = JSONObject(one.toString()).put("createdAt", 50L).put("enabled", false)
            val oldA = store.upsertQuestion(one)
            val oldB = store.upsertQuestion(two)
            val edited = store.upsertQuestion(JSONObject(one.toString()).put("tip", "Lời giải phụ huynh đã sửa"))
            store.upsertQuestion(JSONObject(official.toString()).put("id", "parent-authored"))
            val other = store.createChild("Bé thứ hai").getString("id")
            val db = store.writableDatabase
            fun stats(id: String, child: String, presented: Int, answered: Int, correct: Int, at: Long, last: Int) {
                db.execSQL("INSERT INTO question_stats(qid,child,presented,answered,correct,last_at,last_correct) VALUES(?,?,?,?,?,?,?)",
                    arrayOf<Any>(id, child, presented, answered, correct, at, last))
            }
            fun progress(id: String, child: String, repetitions: Int, updated: Long) {
                db.execSQL("INSERT INTO question_progress(qid,child,repetitions,interval_days,ease,due_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                    arrayOf<Any>(id, child, repetitions, 3, 2.5, 800L, updated))
            }
            stats("vn_lop2_001", "", 1, 1, 1, 50L, 1)
            stats(oldA, "", 3, 2, 1, 100L, 0)
            stats(oldB, "", 5, 4, 3, 200L, 1)
            stats(oldA, other, 2, 1, 0, 300L, 0)
            progress("vn_lop2_001", "", 5, 100L)
            progress(oldA, "", 0, 300L)
            progress(oldB, "", 4, 200L)
            progress(oldA, other, 2, 90L)
            store.rawSet("active_round", JSONObject().put("question", JSONObject().put("id", oldA)).put("ratedIds", JSONArray().put(oldB)).toString())
            store.rawSet("child:$other:extra_queue", JSONArray().put(oldA).put(oldB).put(edited).toString())
            store.saveReview(JSONObject().put("id", "review-one").put("ts", 1L)
                .put("input", JSONObject().put("nonce", "review-nonce")).put("question", JSONObject().put("id", oldB)))
            store.logEvent("answer", JSONObject().put("qid", oldA))
            repeat(2) { store.reconcileOfficialQuestionIds(items) }
            check(!store.questionExists(oldA) && !store.questionExists(oldB))
            check(store.questionExists(edited) && store.questionExists("parent-authored"))
            check(store.questions(enabledOnly = false).length() == 3)
            val question = store.questionById("vn_lop2_001", enabledOnly = false)!!
            check(!question.getBoolean("enabled"))
            val merged = question.getJSONObject("stats")
            check(merged.getInt("presented") == 9 && merged.getInt("answered") == 7 && merged.getInt("correct") == 5)
            check(merged.getBoolean("lastCorrect"))
            val second = store.questionById("vn_lop2_001", false, other)!!.getJSONObject("stats")
            check(second.getInt("answered") == 1 && second.getInt("correct") == 0 && !second.getBoolean("lastCorrect"))
            check(store.progressState("vn_lop2_001").repetitions == 0)
            check(store.progressState("vn_lop2_001", other).repetitions == 2)
            check(store.extraQueue(other) == listOf("vn_lop2_001", edited))
            check(JSONObject(store.get("active_round")).getJSONObject("question").getString("id") == "vn_lop2_001")
            check(JSONObject(store.get("active_round")).getJSONArray("ratedIds").getString(0) == "vn_lop2_001")
            check(store.review("review-one")!!.getJSONObject("question").getString("id") == "vn_lop2_001")
            db.rawQuery("SELECT payload FROM events WHERE type='answer'", null).use {
                check(it.moveToFirst() && JSONObject(it.getString(0)).getString("qid") == "vn_lop2_001")
            }
            val updated = JSONObject(official.toString()).put("tip", "Nội dung chính thức mới")
            store.importOfficialQuestions(JSONArray().put(updated))
            check(!store.questionById("vn_lop2_001", false)!!.getBoolean("enabled"))
            db.rawQuery("SELECT created_at FROM questions WHERE id='vn_lop2_001'", null).use { check(it.moveToFirst() && it.getLong(0) == 50L) }
            try {
                store.importOfficialQuestions(JSONArray().put(JSONObject(updated.toString()).put("tip", "Không được lưu"))
                    .put(JSONObject().put("id", "invalid").put("q", "")))
                error("导入错误必须回滚整批")
            } catch (_: IllegalArgumentException) { }
            check(store.questionById("vn_lop2_001", false)!!.getString("tip") == "Nội dung chính thức mới")
            store.set("bank_auto_sync_hash", "shared-hash")
            store.switchChild(other)
            check(store.get("bank_auto_sync_hash") == "shared-hash")
            store.set("bank_auto_sync_at", "123")
            store.switchChild(LocalStore.DEFAULT_CHILD)
            check(store.get("bank_auto_sync_at") == "123")
            check(LocalStore.isEphemeralKvKey("bank_auto_sync_validators"))
        } finally { store.close(); context.deleteDatabase(name) }
    }
}

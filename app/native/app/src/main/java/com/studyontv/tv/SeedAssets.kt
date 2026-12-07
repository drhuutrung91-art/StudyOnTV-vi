package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Nạp bộ đề mẫu tích hợp sẵn từ `assets/questions.json` (đồng bộ từ `data/seed.json`) khi khởi tạo cơ sở dữ liệu lần đầu. */
object SeedAssets {
    fun ensureQuestions(context: Context, store: LocalStore) {
        try {
            val raw = context.assets.open("questions.json").use { it.readBytes().toString(Charsets.UTF_8) }
            val arr = JSONArray(raw)
            val normalized = JSONArray()
            for (i in 0 until arr.length()) {
                val src = arr.getJSONObject(i)
                val rawType = src.optString("type", "single")
                val type = when (rawType) {
                    "multi" -> "multiple"
                    "short" -> "text"
                    "open" -> "subjective"
                    else -> rawType
                }
                val obj = JSONObject()
                    .put("id", src.optString("id"))
                    .put("subject", src.optString("subject", "Kiến thức chung"))
                    .put("level", src.optString("level", src.optString("grade", "Lớp 2")))
                    .put("difficulty", src.optInt("difficulty", 2))
                    .put("q", src.optString("q", src.optString("stem")))
                    .put("a", src.optJSONArray("a") ?: src.optJSONArray("options") ?: JSONArray())
                    .put("k", if (src.has("k")) src.optInt("k") else src.optInt("answerIndex", 0))
                    .put("tip", src.optString("tip", ""))
                    .put("type", type)
                if (src.has("correctIndices") && !src.isNull("correctIndices")) {
                    obj.put("correctIndices", src.optJSONArray("correctIndices"))
                }
                if (src.has("answers") && !src.isNull("answers")) {
                    obj.put("answers", src.optJSONArray("answers"))
                }
                if (src.has("modelAnswer") && !src.isNull("modelAnswer")) {
                    obj.put("modelAnswer", src.optString("modelAnswer"))
                }
                if (src.has("rubric") && !src.isNull("rubric")) {
                    obj.put("rubric", src.optString("rubric"))
                }
                if (src.has("bank") && !src.isNull("bank")) obj.put("bank", src.optString("bank"))
                if (src.has("language") && !src.isNull("language")) obj.put("language", src.optString("language"))
                if (src.has("image") && !src.isNull("image")) obj.put("image", src.optString("image"))
                if (src.has("images") && !src.isNull("images")) obj.put("images", src.optJSONArray("images"))
                if (src.has("optionImages") && !src.isNull("optionImages")) obj.put("optionImages", src.optJSONArray("optionImages"))
                normalized.put(obj)
            }
            if (normalized.length() > 0) {
                val items = OfficialQuestionBank.normalize(normalized)
                val empty = store.readableDatabase.rawQuery("SELECT 1 FROM questions LIMIT 1", null).use { !it.moveToFirst() }
                if (empty) store.importOfficialQuestions(items)
                else store.reconcileOfficialQuestionIds(items)
            }
            val purged = store.deleteWrittenQuestions()
            if (purged > 0) Diag.info("Seed", "purged $purged text/subjective questions")
        } catch (e: Exception) {
            Diag.warn("Seed", "failed to load bundled questions.json: ${e.message}")
        }
    }
}

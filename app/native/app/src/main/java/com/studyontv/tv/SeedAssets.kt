package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject





object SeedAssets {
    fun ensureQuestions(context: Context, store: LocalStore) {
        if (store.countQuestions() > 0) return
        try {
            val raw = context.assets.open("questions.json").use { it.readBytes().toString(Charsets.UTF_8) }
            val arr = JSONArray(raw)
            val normalized = JSONArray()
            for (i in 0 until arr.length()) {
                val src = arr.getJSONObject(i)
                val obj = JSONObject()
                    .put("id", src.optString("id"))
                    .put("subject", src.optString("subject", "Kiến thức chung"))
                    .put("level", src.optString("level", src.optString("grade", "Lớp 2")))
                    .put("difficulty", src.optInt("difficulty", 2))
                    .put("q", src.optString("q", src.optString("stem")))
                    .put("a", src.optJSONArray("a") ?: src.optJSONArray("options"))
                    .put("k", if (src.has("k")) src.optInt("k") else src.optInt("answerIndex", 0))
                    .put("tip", src.optString("tip", ""))
                if (src.has("type") && !src.isNull("type")) obj.put("type", src.optString("type"))
                if (src.has("correctIndices") && !src.isNull("correctIndices")) {
                    obj.put("correctIndices", src.optJSONArray("correctIndices"))
                }
                if (src.has("answers") && !src.isNull("answers")) {
                    obj.put("answers", src.optJSONArray("answers"))
                }
                if (src.has("bank") && !src.isNull("bank")) obj.put("bank", src.optString("bank"))
                if (src.has("language") && !src.isNull("language")) obj.put("language", src.optString("language"))
                normalized.put(obj)
            }
            store.importQuestions(normalized)
        } catch (e: Exception) {
            
        }
    }
}

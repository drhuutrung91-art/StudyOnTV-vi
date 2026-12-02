package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject

/** Chỉ sửa snapshot ra đề: chỉ số đáp án, nội dung lựa chọn và ảnh minh họa lựa chọn cùng dịch chuyển theo một hoán vị; ngân hàng đề gốc giữ nguyên thứ tự. */
object QuestionOptions {
    fun shuffled(question: JSONObject): JSONObject {
        if (question.optString("type", "single") !in listOf("single", "multiple")) return question
        val options = question.optJSONArray("a") ?: return question
        if (options.length() <= 1) return JSONObject(question.toString())
        val order = (0 until options.length()).shuffled()
        return permute(question, order)
    }

    /** Sắp xếp lại các lựa chọn, ảnh lựa chọn và chỉ số đáp án đúng theo ánh xạ chỉ số mới-cũ cho trước (tách thành hàm tất định để unit test kiểm chứng mọi hoán vị). */
    internal fun permute(question: JSONObject, order: List<Int>): JSONObject {
        val options = question.optJSONArray("a") ?: return question
        val copy = JSONObject(question.toString())
        copy.put("a", JSONArray(order.map { options.getString(it) }))
        val optionImages = question.optJSONArray("optionImages")
        if (optionImages != null && optionImages.length() > 0) {
            copy.put("optionImages", JSONArray(order.map { optionImages.optString(it) }))
        }
        if (question.optString("type", "single") == "multiple") {
            val correct = question.getJSONArray("correctIndices")
            copy.put("correctIndices", JSONArray((0 until correct.length()).map { order.indexOf(correct.getInt(it)) }.sorted()))
        } else {
            copy.put("k", order.indexOf(question.getInt("k")))
        }
        return copy
    }
}

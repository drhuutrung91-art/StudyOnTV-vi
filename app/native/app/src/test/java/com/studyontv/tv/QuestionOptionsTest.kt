package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class QuestionOptionsTest {
    @Test
    fun singleChoiceKeepsOptionsOptionImagesAndAnswerAligned() {
        val original = JSONObject()
            .put("type", "single")
            .put("q", "Chọn con mèo")
            .put("a", JSONArray(listOf("Con chó", "Con mèo", "Con chim", "Con cá")))
            .put("optionImages", JSONArray(listOf("/api/media/dog.png", "/api/media/cat.png", "", "/api/media/fish.png")))
            .put("k", 1)

        val permuted = QuestionOptions.permute(original, listOf(3, 1, 0, 2))
        assertEquals("Con cá", permuted.getJSONArray("a").getString(0))
        assertEquals("Con mèo", permuted.getJSONArray("a").getString(1))
        assertEquals("Con chó", permuted.getJSONArray("a").getString(2))
        assertEquals("Con chim", permuted.getJSONArray("a").getString(3))
        assertEquals("/api/media/fish.png", permuted.getJSONArray("optionImages").getString(0))
        assertEquals("/api/media/cat.png", permuted.getJSONArray("optionImages").getString(1))
        assertEquals("/api/media/dog.png", permuted.getJSONArray("optionImages").getString(2))
        assertEquals("", permuted.getJSONArray("optionImages").getString(3))
        assertEquals(1, permuted.getInt("k"))
        // Ảnh chụp câu hỏi gốc không bị thay đổi tại chỗ
        assertEquals("Con chó", original.getJSONArray("a").getString(0))

        // Trộn ngẫu nhiên 30 lần để kiểm tra văn bản, hình ảnh và đáp án đúng luôn khớp nhau
        val expectedImgByOption = mapOf(
            "Con chó" to "/api/media/dog.png",
            "Con mèo" to "/api/media/cat.png",
            "Con chim" to "",
            "Con cá" to "/api/media/fish.png"
        )
        repeat(30) {
            val shuffled = QuestionOptions.shuffled(original)
            val opts = shuffled.getJSONArray("a")
            val imgs = shuffled.getJSONArray("optionImages")
            val k = shuffled.getInt("k")
            assertEquals("Con mèo", opts.getString(k))
            assertEquals("/api/media/cat.png", imgs.getString(k))
            for (i in 0 until opts.length()) {
                assertEquals(expectedImgByOption[opts.getString(i)], imgs.getString(i))
            }
        }
    }

    @Test
    fun multipleChoiceKeepsCorrectIndicesSortedAndOptionImagesAligned() {
        val original = JSONObject()
            .put("type", "multiple")
            .put("q", "Chọn số chẵn")
            .put("a", JSONArray(listOf("1", "2", "3", "4")))
            .put("optionImages", JSONArray(listOf("img1", "img2", "img3", "img4")))
            .put("correctIndices", JSONArray(listOf(1, 3)))

        val permuted = QuestionOptions.permute(original, listOf(3, 0, 1, 2))
        val opts = permuted.getJSONArray("a")
        val imgs = permuted.getJSONArray("optionImages")
        val correct = permuted.getJSONArray("correctIndices")
        assertEquals(listOf("4", "1", "2", "3"), (0 until opts.length()).map { opts.getString(it) })
        assertEquals(listOf("img4", "img1", "img2", "img3"), (0 until imgs.length()).map { imgs.getString(it) })
        assertEquals(listOf(0, 2), (0 until correct.length()).map { correct.getInt(it) })

        repeat(20) {
            val shuffled = QuestionOptions.shuffled(original)
            val sOpts = shuffled.getJSONArray("a")
            val sImgs = shuffled.getJSONArray("optionImages")
            val sCorrect = shuffled.getJSONArray("correctIndices")
            val indices = (0 until sCorrect.length()).map { sCorrect.getInt(it) }
            assertEquals(indices.sorted(), indices)
            assertEquals(setOf("2", "4"), indices.map { sOpts.getString(it) }.toSet())
            assertEquals(setOf("img2", "img4"), indices.map { sImgs.getString(it) }.toSet())
        }
    }

    @Test
    fun nonChoiceTypesReturnUnchanged() {
        val booleanQ = JSONObject().put("type", "boolean").put("a", JSONArray(listOf("Đúng", "Sai"))).put("k", 0)
        val textQ = JSONObject().put("type", "text").put("answers", JSONArray(listOf("42")))
        assertSame(booleanQ, QuestionOptions.shuffled(booleanQ))
        assertSame(textQ, QuestionOptions.shuffled(textQ))
    }
}

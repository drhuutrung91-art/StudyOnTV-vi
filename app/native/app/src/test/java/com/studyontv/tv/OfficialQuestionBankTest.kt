package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfficialQuestionBankTest {
    @Test
    fun legacyFileResolvesToBundledIdWithoutChangingItsContent() {
        val bundled = JSONArray("""[{"id":"vn_lop2_001","q":"1+1=?","a":["1","2"],"k":1}]""")
        val legacy = JSONArray("""[{"k":1,"a":["1","2"],"q":"1+1=?","type":"single","difficulty":2}]""")
        val result = OfficialQuestionBank.normalize(legacy, bundled)
        assertEquals("vn_lop2_001", result.getJSONObject(0).getString("id"))
        assertFalse(legacy.getJSONObject(0).has("id"))
        legacy.getJSONObject(0).put("tip", "Phụ huynh đã sửa")
        assertNotEquals("vn_lop2_001", OfficialQuestionBank.normalize(legacy, bundled).getJSONObject(0).getString("id"))
        try {
            OfficialQuestionBank.normalize(JSONArray("""[{"id":"same"},{"id":"same"}]"""))
            fail("重复 ID 不能覆盖同一批中的另一道题")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun referencesChangeWithoutRewritingAnswersOrQuestionText() {
        val round = JSONObject("""{"question":{"id":"old","q":"old","a":["old","other"]},"studyDeck":[{"id":"old"}],"ratedIds":["old"],"presentedIds":["old"],"result":{"qid":"old"}}""")
        assertTrue(OfficialQuestionBank.rewriteReferences(round, mapOf("old" to "vn_lop2_001")))
        assertEquals("vn_lop2_001", round.getJSONObject("question").getString("id"))
        assertEquals("old", round.getJSONObject("question").getString("q"))
        assertEquals("old", round.getJSONObject("question").getJSONArray("a").getString(0))
        assertEquals("vn_lop2_001", round.getJSONArray("studyDeck").getJSONObject(0).getString("id"))
        assertEquals("vn_lop2_001", round.getJSONArray("ratedIds").getString(0))
        assertEquals("vn_lop2_001", round.getJSONArray("presentedIds").getString(0))
        assertEquals("vn_lop2_001", round.getJSONObject("result").getString("qid"))
        val queue = JSONArray("""["old","unchanged"]""")
        OfficialQuestionBank.rewriteReferences(queue, mapOf("old" to "vn_lop2_001"))
        assertEquals("""["vn_lop2_001","unchanged"]""", queue.toString())
        assertFalse(OfficialQuestionBank.rewriteReferences(round, mapOf("old" to "vn_lop2_001")))
    }
}

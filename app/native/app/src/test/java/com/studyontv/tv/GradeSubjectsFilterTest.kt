package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeSubjectsFilterTest {

    @Test
    fun parseGradeSubjectsNormalizesAndPreservesEmptySubjectListAsAllSubjects() {
        val raw = JSONObject()
            .put(" Lớp 3 ", JSONArray(listOf("Tiếng Anh", " Tiếng Anh ", "", "Toán")))
            .put("Lớp 4", JSONArray())
            .put("   ", JSONArray(listOf("Tiếng Việt")))
        val parsed = LocalStore.parseGradeSubjects(raw)
        assertEquals(2, parsed.size)
        assertEquals(listOf("Tiếng Anh", "Toán"), parsed["Lớp 3"])
        assertEquals(emptyList<String>(), parsed["Lớp 4"])
    }

    @Test
    fun buildScopeFilterFallsBackToLegacyCartesianProductWhenGradeSubjectsEmpty() {
        val filter = LocalStore.buildScopeFilter(
            subjects = listOf("Toán", "Tiếng Anh"),
            levels = listOf("Lớp 3", "Lớp 4"),
            selectedLevel = "Lớp 3",
            banks = listOf("Bộ đề mặc định"),
            gradeSubjects = emptyMap()
        )
        assertTrue(filter.clause.contains("questions.subject IN (?,?)"))
        assertTrue(filter.clause.contains("questions.level IN (?,?)"))
        assertTrue(filter.clause.contains("questions.level=?"))
        assertTrue(filter.clause.contains("questions.bank IN (?) OR questions.bank=''"))
        assertEquals(listOf("Toán", "Tiếng Anh", "Lớp 3", "Lớp 4", "Lớp 3", "Bộ đề mặc định"), filter.args)
    }

    @Test
    fun buildScopeFilterUsesParameterizedGradeSubjectPairsAndPreventsCrossGradeLeak() {
        val gs = linkedMapOf(
            "Lớp 3" to listOf("Tiếng Anh"),
            "Lớp 4" to listOf("Tiếng Việt", "Toán")
        )
        val filter = LocalStore.buildScopeFilter(
            subjects = listOf("Toán"), // legacy quizSubjects must be ignored when explicitSubjectFilter=false
            levels = listOf("Lớp 1"),
            selectedLevel = "",
            banks = listOf("Sách giáo khoa"),
            gradeSubjects = gs,
            explicitSubjectFilter = false
        )
        assertEquals(
            " AND ((questions.level=? AND questions.subject IN (?)) OR (questions.level=? AND questions.subject IN (?,?))) AND questions.bank IN (?)",
            filter.clause
        )
        assertEquals(listOf("Lớp 3", "Tiếng Anh", "Lớp 4", "Tiếng Việt", "Toán", "Sách giáo khoa"), filter.args)

        // In-memory semantic matcher agrees with SQL filter
        assertTrue(LocalStore.matchesGradeSubjects("Lớp 3", "Tiếng Anh", gs))
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 3", "Toán", gs))
        assertTrue(LocalStore.matchesGradeSubjects("Lớp 4", "Tiếng Việt", gs))
        assertTrue(LocalStore.matchesGradeSubjects("Lớp 4", "Toán", gs))
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 4", "Tiếng Anh", gs))
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 5", "Tiếng Việt", gs))
    }

    @Test
    fun buildScopeFilterRespectsSelectedLevelAndAllSubjectsForGrade() {
        val gs = linkedMapOf(
            "Lớp 3" to listOf("Tiếng Anh"),
            "Lớp 4" to emptyList()
        )

        // Selected level with specific subjects
        val f3 = LocalStore.buildScopeFilter(selectedLevel = "Lớp 3", gradeSubjects = gs)
        assertEquals(" AND (questions.level=? AND questions.subject IN (?))", f3.clause)
        assertEquals(listOf("Lớp 3", "Tiếng Anh"), f3.args)
        assertTrue(LocalStore.matchesGradeSubjects("Lớp 3", "Tiếng Anh", gs, selectedLevel = "Lớp 3"))
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 3", "Toán", gs, selectedLevel = "Lớp 3"))
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 4", "Tiếng Anh", gs, selectedLevel = "Lớp 3"))

        // Selected level with empty subject list => all subjects in that grade
        val f4 = LocalStore.buildScopeFilter(selectedLevel = "Lớp 4", gradeSubjects = gs)
        assertEquals(" AND questions.level=?", f4.clause)
        assertEquals(listOf("Lớp 4"), f4.args)
        assertTrue(LocalStore.matchesGradeSubjects("Lớp 4", "Khoa học", gs, selectedLevel = "Lớp 4"))

        // Selected level not present in gradeSubjects => empty result guard
        val f5 = LocalStore.buildScopeFilter(selectedLevel = "Lớp 5", gradeSubjects = gs)
        assertEquals(" AND 1=0", f5.clause)
        assertTrue(f5.args.isEmpty())
        assertFalse(LocalStore.matchesGradeSubjects("Lớp 5", "Toán", gs, selectedLevel = "Lớp 5"))
    }
}

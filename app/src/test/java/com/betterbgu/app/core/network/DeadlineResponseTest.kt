package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineResponseTest {
    private val ids = listOf(1L, 2L)
    private fun assignments(body: String) = MoodleAssignmentsGradesParsers.parseAssignmentsByCoursesJson(
        rawJson = body,
        requestedCourseIds = ids,
    )

    private fun quizzes(body: String) = MoodleQuizParsers.parseQuizzesByCoursesJson(
        rawJson = body,
        baseUrl = "https://example.invalid",
        requestedCourseIds = ids,
    )

    @Test
    fun invalidEnvelopesMustNotBecomeEmptySnapshots() {
        for (body in listOf("<html>Unavailable</html>", "{}", "[]", """{"courses":null,"quizzes":{}}""")) {
            assertThrows(IncompleteDeadlineResponse::class.java) { assignments(body) }
            assertThrows(IncompleteDeadlineResponse::class.java) { quizzes(body) }
        }
    }

    @Test
    fun onlyExplicitlyEmptyAssignmentCoursesMayClearRows() {
        val result = assignments("""{"courses":[{"id":1,"assignments":[]}]}""")
        assertTrue(result.getValue(1L).isEmpty())
        assertTrue(2L !in result)
        assertTrue(assignments("""{"courses":[]}""").isEmpty())
    }

    @Test
    fun validFlatQuizResponseIncludesCoursesWithNoVisibleQuizzes() {
        val result = quizzes("""{"quizzes":[{"course":1,"id":7},{"course":2,"id":8,"visible":0}],"warnings":[]}""")
        assertEquals(7L, result.getValue(1L).single().quizId)
        assertTrue(result.getValue(2L).isEmpty())
        val empty = quizzes("""{"quizzes":[],"warnings":[]}""")
        assertEquals(ids.toSet(), empty.keys)
        assertTrue(empty.values.all { it.isEmpty() })
    }

    @Test
    fun courseWarningsProtectEvenPartiallyReturnedRows() {
        val warning = """[{"item":"course","itemid":2,"warningcode":"invalidcourse"}]"""
        val result = assignments(
            """{"courses":[{"id":1,"assignments":[]},{"id":2,"assignments":[{"id":9}]}],"warnings":$warning}""",
        )
        assertEquals(setOf(1L), result.keys)
        assertEquals(setOf(1L), quizzes("""{"quizzes":[{"course":2,"id":8}],"warnings":$warning}""").keys)
    }

    @Test
    fun unscopedOrInvalidWarningsRejectTheEntireSnapshot() {
        for (warnings in listOf("null", "{}", "[{}]", """[{"item":"course","itemid":3}]""", """[{"item":"quiz","itemid":1}]""")) {
            val body = """{"courses":[],"quizzes":[],"warnings":$warnings}"""
            assertThrows(IncompleteDeadlineResponse::class.java) { assignments(body) }
            assertThrows(IncompleteDeadlineResponse::class.java) { quizzes(body) }
        }
    }

    @Test
    fun assignmentModuleAccessWarningsKeepVisibleAssignments() {
        val body = """
            {
              "courses": [
                {"id": 1, "fullname": "Course 1", "assignments": [{"id": 10, "cmid": 100, "course": 1, "name": "HW 1"}]},
                {"id": 2, "fullname": "Course 2", "assignments": []}
              ],
              "warnings": [
                {"item": "module", "itemid": 3399999, "warningcode": "1", "message": "No access rights in module context"}
              ]
            }
        """.trimIndent()
        val result = assignments(body)
        assertEquals(setOf(1L, 2L), result.keys)
        assertEquals(listOf(10L), result.getValue(1L).map { it.assignId })
        assertTrue(result.getValue(2L).isEmpty())

        // Quiz endpoint does not emit module warnings, so module warnings remain rejected there.
        val quizErr = assertThrows(IncompleteDeadlineResponse::class.java) {
            quizzes("""{"quizzes":[],"warnings":[{"item":"module","itemid":3399999,"warningcode":"1"}]}""")
        }
        assertEquals("unexpected_warning_item", quizErr.reasonCode)
    }

    @Test
    fun assignmentRejectsUnexpectedOrMalformedModuleWarnings() {
        val badCodes = listOf(
            """[{"item":"module","itemid":3399999,"warningcode":"2"}]""",
            """[{"item":"module","itemid":3399999}]""",
            """[{"item":"module","itemid":0,"warningcode":"1"}]""",
            """[{"item":"module","warningcode":"1"}]""",
        )
        for (warnings in badCodes) {
            val body = """{"courses":[{"id":1,"assignments":[]}],"warnings":$warnings}"""
            assertThrows(IncompleteDeadlineResponse::class.java) { assignments(body) }
        }
    }

    @Test
    fun invalidRowsCannotTurnIntoDeletions() {
        for (course in listOf(
            """{"id":1}""",
            """{"id":3,"assignments":[]}""",
            """{"id":1,"assignments":[{"id":4},{}]}""",
            """{"id":1,"assignments":[{"id":4,"course":2}]}""",
            """{"id":1,"assignments":[{"id":4},{"id":4}]}""",
        )) {
            assertThrows(IncompleteDeadlineResponse::class.java) { assignments("""{"courses":[$course]}""") }
        }
        for (row in listOf("null", """{"id":7}""", """{"course":2}""", """{"course":3,"id":7}""", """{"id":0,"course":1}""")) {
            assertThrows(IncompleteDeadlineResponse::class.java) { quizzes("""{"quizzes":[{"id":6,"course":1},$row]}""") }
        }
    }
}

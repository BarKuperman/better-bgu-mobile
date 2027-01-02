package com.betterbgu.app.feature.syllabus

import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.network.ParsedCourseSyllabus
import com.betterbgu.app.core.network.SyllabusEvaluationItem
import com.betterbgu.app.core.network.SyllabusLanguageState
import com.betterbgu.app.core.network.SyllabusSectionBlock
import com.betterbgu.app.core.network.SyllabusStaffGroupOption
import com.betterbgu.app.core.network.SyllabusStaffSession
import com.betterbgu.app.core.network.SyllabusStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyllabusRulesTest {

    @Test
    fun shouldAutoLoadInitial_onlyWhenNeverSynced() {
        assertTrue(SyllabusRules.shouldAutoLoadInitial(entity = null, hasAttemptedInitialLoad = false))
        assertFalse(SyllabusRules.shouldAutoLoadInitial(entity = null, hasAttemptedInitialLoad = true))

        val unsyncedRow = sampleEntity(lastSyncedAt = 0L)
        assertTrue(SyllabusRules.shouldAutoLoadInitial(unsyncedRow, hasAttemptedInitialLoad = false))

        // Even if synced days ago, Syllabus is manual-refresh-only!
        val oldSyncedRow = sampleEntity(lastSyncedAt = 1_000_000L)
        assertFalse(SyllabusRules.shouldAutoLoadInitial(oldSyncedRow, hasAttemptedInitialLoad = false))

        val notAvailableRow = sampleEntity(status = SyllabusStatus.NOT_AVAILABLE, lastSyncedAt = 1_000_000L)
        assertFalse(SyllabusRules.shouldAutoLoadInitial(notAvailableRow, hasAttemptedInitialLoad = false))
    }

    @Test
    fun formatCourseHubSubtitle_handlesAllStates() {
        assertEquals("Tap to load", SyllabusRules.formatCourseHubSubtitle(null))
        assertEquals("Tap to load", SyllabusRules.formatCourseHubSubtitle(sampleEntity(lastSyncedAt = 0L)))
        assertEquals(
            "Not published",
            SyllabusRules.formatCourseHubSubtitle(sampleEntity(status = SyllabusStatus.NOT_AVAILABLE)),
        )
        assertEquals(
            "3.5 credits · 8 sections",
            SyllabusRules.formatCourseHubSubtitle(sampleEntity(creditsText = "3.5", sectionsCount = 8)),
        )
        assertEquals(
            "2 credits · 1 section",
            SyllabusRules.formatCourseHubSubtitle(sampleEntity(creditsText = "2", sectionsCount = 1)),
        )
        assertEquals(
            "5 sections",
            SyllabusRules.formatCourseHubSubtitle(sampleEntity(creditsText = "", sectionsCount = 5)),
        )
        assertEquals(
            "Available",
            SyllabusRules.formatCourseHubSubtitle(sampleEntity(creditsText = "", sectionsCount = 0)),
        )
    }

    @Test
    fun resolveActivePayload_prefersActiveLanguageAndFallsBackToCachedAlternate() {
        val he = ParsedCourseSyllabus(1L, "u1", SyllabusLanguageState.HEBREW, true, "עברית")
        val en = ParsedCourseSyllabus(1L, "u2", SyllabusLanguageState.ENGLISH, false, "English")

        val heActive = sampleEntity(
            activeLanguageState = SyllabusLanguageState.HEBREW,
            hebrewPayloadJson = "HE",
            englishPayloadJson = "EN",
        )
        val decodedHe = SyllabusRules.resolveActivePayload(heActive) { if (it == "HE") he else if (it == "EN") en else null }
        assertEquals("עברית", decodedHe?.title)

        val enMissingActive = sampleEntity(
            activeLanguageState = SyllabusLanguageState.ENGLISH,
            hebrewPayloadJson = "HE",
            englishPayloadJson = null,
        )
        val fallback = SyllabusRules.resolveActivePayload(enMissingActive) { if (it == "HE") he else null }
        assertNotNull(fallback)
        assertEquals("עברית", fallback?.title)

        val unavailable = sampleEntity(status = SyllabusStatus.NOT_AVAILABLE, hebrewPayloadJson = "HE")
        assertNull(SyllabusRules.resolveActivePayload(unavailable) { he })
    }

    @Test
    fun staffGroupOptions_hidesFilterForSingleGroupAndShowsForMultipleGroups() {
        val singleGroupOpts = listOf(
            SyllabusStaffGroupOption("all_groups", "הכל"),
            SyllabusStaffGroupOption("1", "קבוצה 1"),
        )
        val singleGroupSessions = listOf(
            SyllabusStaffSession(groupId = "1", mainGroupId = "1", roleType = "Lecture", name = "Prof A"),
            SyllabusStaffSession(groupId = "11", mainGroupId = "1", roleType = "Exercise", name = "TA B"),
        )
        assertFalse(SyllabusRules.shouldShowGroupFilter(singleGroupOpts, singleGroupSessions))

        val multiGroupOpts = listOf(
            SyllabusStaffGroupOption("all_groups", "All groups"),
            SyllabusStaffGroupOption("1", "Group 1"),
            SyllabusStaffGroupOption("2", "Group 2"),
        )
        val multiGroupSessions = listOf(
            SyllabusStaffSession(groupId = "1", mainGroupId = "1", roleType = "Lecture", name = "Prof A"),
            SyllabusStaffSession(groupId = "2", mainGroupId = "2", roleType = "Lecture", name = "Prof B"),
        )
        assertTrue(SyllabusRules.shouldShowGroupFilter(multiGroupOpts, multiGroupSessions))
        assertEquals(2, SyllabusRules.filterStaffSessions(multiGroupSessions, SyllabusRules.ALL_GROUPS_VALUE).size)
        assertEquals(
            listOf("Prof B"),
            SyllabusRules.filterStaffSessions(multiGroupSessions, "2").map { it.name },
        )
    }

    @Test
    fun groupStaffByInstructor_consolidatesMultipleSessionsPerPersonAndMergesIdenticalSlots() {
        val sessions = listOf(
            SyllabusStaffSession(
                groupId = "1",
                mainGroupId = "1",
                roleType = "Lecture",
                name = "Prof. Y. OREN",
                email = "yos@bgu.ac.il",
                officeHours = "Sun 16:00",
                instructionMode = "Hybrid",
                location = "[26] Kreitman, room 6",
                schedule = "Sunday 13:00-16:00",
            ),
            // Same instructor teaching a second lecture in Group 2 -> grouped under same person card
            SyllabusStaffSession(
                groupId = "2",
                mainGroupId = "2",
                roleType = "Lecture",
                name = "Prof. Y. OREN",
                email = "YOS@bgu.ac.il",
                officeHours = "Sun 16:00",
                instructionMode = "Classroom",
                location = "[35] Deichmann, room 311",
                schedule = "Wednesday 09:00-12:00",
            ),
            // TA teaching 2 different exercise slots (Groups 11 & 12) + 1 identical slot shared with Group 21
            SyllabusStaffSession(
                groupId = "11",
                mainGroupId = "1",
                roleType = "Exercise",
                name = "MR. N. DOLEV",
                email = "nivdol@post.bgu.ac.il",
                instructionMode = "Hybrid",
                location = "[90] Bldg 90, room 222",
                schedule = "Wednesday 14:00-15:00",
            ),
            SyllabusStaffSession(
                groupId = "21",
                mainGroupId = "2",
                roleType = "Exercise",
                name = "MR. N. DOLEV",
                email = "nivdol@post.bgu.ac.il",
                instructionMode = "Hybrid",
                location = "[90] Bldg 90, room 222",
                schedule = "Wednesday 14:00-15:00",
            ),
            SyllabusStaffSession(
                groupId = "12",
                mainGroupId = "1",
                roleType = "Exercise",
                name = "MR. N. DOLEV",
                email = "nivdol@post.bgu.ac.il",
                instructionMode = "Classroom",
                location = "[90] Bldg 90, room 222",
                schedule = "Wednesday 15:00-16:00",
            ),
        )

        val grouped = SyllabusRules.groupStaffByInstructor(sessions)
        assertEquals(2, grouped.size)

        assertEquals("Prof. Y. OREN", grouped[0].name)
        assertEquals(listOf("Lecture"), grouped[0].roles)
        assertEquals(2, grouped[0].sessions.size)
        assertEquals(listOf("1"), grouped[0].sessions[0].groupIds)
        assertEquals(listOf("2"), grouped[0].sessions[1].groupIds)

        assertEquals("MR. N. DOLEV", grouped[1].name)
        assertEquals(listOf("Exercise"), grouped[1].roles)
        assertEquals(2, grouped[1].sessions.size)
        assertEquals(listOf("11", "21"), grouped[1].sessions[0].groupIds)
        assertEquals(listOf("12"), grouped[1].sessions[1].groupIds)

        assertEquals("Group 11", SyllabusRules.formatSessionGroupLabel(listOf("11"), isRtl = false))
        assertEquals("קבוצה 11", SyllabusRules.formatSessionGroupLabel(listOf("11"), isRtl = true))
        assertEquals("Groups 11, 21", SyllabusRules.formatSessionGroupLabel(listOf("11", "21"), isRtl = false))
        assertEquals("קבוצות 11, 21", SyllabusRules.formatSessionGroupLabel(listOf("11", "21"), isRtl = true))
    }

    @Test
    fun computeEvaluationSegments_excludesNonNumericBonusRowsAndNormalizes() {
        val items = listOf(
            SyllabusEvaluationItem("Homework", "30%", 30.0),
            SyllabusEvaluationItem("Final Exam", "70%", 70.0),
            SyllabusEvaluationItem("Bonus", "ללא", null, comment = "Up to 5 points"),
            SyllabusEvaluationItem("Attendance", "0%", 0.0),
        )
        val segments = SyllabusRules.computeEvaluationSegments(items)
        assertEquals(2, segments.size)
        assertEquals(0, segments[0].itemIndex)
        assertEquals(0.3f, segments[0].fraction, 0.001f)
        assertEquals(1, segments[1].itemIndex)
        assertEquals(0.7f, segments[1].fraction, 0.001f)
    }

    @Test
    fun buildSectionAnchors_usesBlockTitlesAndSensibleFallbacks() {
        val anchors = SyllabusRules.buildSectionAnchors(
            listOf(
                SyllabusSectionBlock(type = "course_info", order = 1, title = "פרטי הקורס"),
                SyllabusSectionBlock(type = "manner_sessment", order = 2, title = ""),
                SyllabusSectionBlock(type = "free_text", order = 3, title = "קורסי קדם"),
            ),
        )
        assertEquals(listOf("פרטי הקורס", "Evaluation", "קורסי קדם"), anchors.map { it.label })
        assertEquals(listOf(0, 1, 2), anchors.map { it.blockIndex })
    }

    private fun sampleEntity(
        status: String = SyllabusStatus.AVAILABLE,
        activeLanguageState: Int = SyllabusLanguageState.ENGLISH,
        hebrewPayloadJson: String? = null,
        englishPayloadJson: String? = null,
        creditsText: String = "3.5",
        sectionsCount: Int = 8,
        lastSyncedAt: Long = 1_763_200_000_000L,
    ) = CourseSyllabusEntity(
        courseId = 68800L,
        syllabusId = 1354L,
        syllabusUrl = "https://moodle.bgu.ac.il/moodle/local/syllabus_creator/syllabus_view.php?id=1354&preview=1&state=2",
        status = status,
        activeLanguageState = activeLanguageState,
        availableLanguagesJson = "[]",
        hebrewPayloadJson = hebrewPayloadJson,
        englishPayloadJson = englishPayloadJson,
        creditsText = creditsText,
        sectionsCount = sectionsCount,
        lastSyncedAt = lastSyncedAt,
    )
}

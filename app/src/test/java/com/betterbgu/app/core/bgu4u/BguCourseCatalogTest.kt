package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.Bgu4uParsers
import com.betterbgu.app.core.network.bgu4u.Bgu4uPdfParsers
import com.betterbgu.app.feature.bgu4u.Bgu4uCourseCardModel
import com.betterbgu.app.feature.bgu4u.Bgu4uViewModel
import com.betterbgu.app.feature.bgu4u.DistributionGradeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class BguCourseCatalogTest {

    private fun sampleCatalog(campus: BguCampus = BguCampus.BEER_SHEVA): BguCampusCatalog {
        val json = """
            {
              "v": 1,
              "campus": ${campus.institutionCode},
              "generatedAt": "2026-12-31",
              "minYear": 2015,
              "maxYear": 2027,
              "depts": {
                "202": "מדעי המחשב",
                "101": "פסיכולוגיה"
              },
              "courses": [
                {
                  "c": "202.1.1031",
                  "n": "מבני נתונים",
                  "a": ["מבני נתונים 1"],
                  "t": [20271, 20262, 20261, 20251]
                },
                {
                  "c": "202.1.1011",
                  "n": "מבוא למדעי המחשב - פייתון",
                  "a": ["מבוא למדעי המחשב", "מבוא לתכנות"],
                  "t": [20261, 20251, 20241]
                },
                {
                  "c": "202.1.0999",
                  "n": "מבני נתונים ישן",
                  "t": [20181, 20171]
                },
                {
                  "c": "101.1.0018",
                  "n": "שיפוט וקבלת החלטות",
                  "a": ["שיפוט והסקה בתנאי אי ודאות - א"],
                  "t": [20262, 20252]
                }
              ]
            }
        """.trimIndent()
        return BguCourseCatalogParser.parseJson(json, campus)
    }

    @Test
    fun bundledAssetsParseAndEnforceCampusIsolation() {
        val assetsDir = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Expected app/src/main/assets directory", assetsDir)

        val bsFile = File(assetsDir!!, BguCampus.BEER_SHEVA.assetFileName)
        val eilatFile = File(assetsDir, BguCampus.EILAT.assetFileName)
        assertTrue("Beer-Sheva catalog asset missing", bsFile.isFile)
        assertTrue("Eilat catalog asset missing", eilatFile.isFile)

        val bsCatalog = BguCourseCatalogParser.parseGzip(bsFile.readBytes(), BguCampus.BEER_SHEVA)
        val eilatCatalog = BguCourseCatalogParser.parseGzip(eilatFile.readBytes(), BguCampus.EILAT)

        assertEquals(BguCampus.BEER_SHEVA, bsCatalog.campus)
        assertEquals(BguCampus.EILAT, eilatCatalog.campus)
        assertTrue("Expected >10,000 Beer-Sheva courses, got ${bsCatalog.courses.size}", bsCatalog.courses.size > 10_000)
        assertTrue("Expected >500 Eilat courses, got ${eilatCatalog.courses.size}", eilatCatalog.courses.size > 500)
        assertTrue("Expected Beer-Sheva departments", bsCatalog.departments.isNotEmpty())
        assertTrue("Expected Eilat departments", eilatCatalog.departments.isNotEmpty())

        // Cross-campus parse MUST throw (Beer-Sheva and Eilat are never mixed)
        val crossCampusError = runCatching {
            BguCourseCatalogParser.parseGzip(eilatFile.readBytes(), BguCampus.BEER_SHEVA)
        }.exceptionOrNull()
        assertNotNull("Cross-campus catalog must be rejected", crossCampusError)

        // Verify real CS 202 -> 232 migration unification:
        // 1. Same suffix + same name: 202.1.3051 -> 232.1.3051
        val seCourse = bsCatalog.coursesByCode["232.1.3051"]
        assertNotNull("Expected 232.1.3051 in Beer-Sheva catalog", seCourse)
        assertTrue("Expected 202.1.3051 linked to 232.1.3051", "202.1.3051" in seCourse!!.previousCodes)
        assertEquals(seCourse, bsCatalog.coursesByCode["202.1.3051"])
        assertEquals("232.1.3051", seCourse.courseCodeForTerm(BguCatalogTerm(2027, 1)))
        assertEquals("202.1.3051", seCourse.courseCodeForTerm(BguCatalogTerm(2026, 1)))

        // 2. Changed suffix + exact same name: 202.1.2081 -> 232.1.2082 (SPL),
        //    while 232.1.2081 (different new course reusing suffix .1.2081) stays separate!
        val splCourse = bsCatalog.coursesByCode["232.1.2082"]
        assertNotNull("Expected 232.1.2082 in Beer-Sheva catalog", splCourse)
        assertTrue("Expected 202.1.2081 linked to 232.1.2082", "202.1.2081" in splCourse!!.previousCodes)
        assertEquals("202.1.2081", splCourse.courseCodeForTerm(BguCatalogTerm(2026, 2)))
        assertEquals("232.1.2082", splCourse.courseCodeForTerm(BguCatalogTerm(2027, 1)))

        val hpcCourse = bsCatalog.coursesByCode["232.1.2081"]
        assertNotNull("Expected 232.1.2081 in Beer-Sheva catalog", hpcCourse)
        assertTrue("232.1.2081 should not falsely inherit 202.1.2081", hpcCourse!!.previousCodes.isEmpty())

        // Searching by old code finds the unified successor course immediately
        val byOldCode = BguCourseCatalogRules.search(bsCatalog, "202.1.2081")
        assertEquals("232.1.2082", byOldCode.first().course.courseCode)
        assertEquals("202.1.2081", byOldCode.first().matchedPreviousCode)

        val byTitle = BguCourseCatalogRules.search(bsCatalog, "מעבדה מורחבת בתכנות מערכות")
        assertEquals("232.1.2082", byTitle.first().course.courseCode)
        assertEquals("202.1.2081", byTitle.first().matchedPreviousCode)
    }

    @Test
    fun searchMatchesCode8DigitsTitleAndHistoricalAliases() {
        val catalog = sampleCatalog()

        // 8-digit code match
        val by8Digits = BguCourseCatalogRules.search(catalog, "20211031")
        assertEquals("202.1.1031", by8Digits.first().course.courseCode)
        assertNull(by8Digits.first().matchedAlias)

        // Historical alias match tags matchedAlias
        val byOldName = BguCourseCatalogRules.search(catalog, "מבוא לתכנות")
        assertEquals(1, byOldName.size)
        assertEquals("202.1.1011", byOldName.first().course.courseCode)
        assertEquals("מבוא לתכנות", byOldName.first().matchedAlias)

        // Active recent course ranks ahead of retired course with overlapping title
        val byTitle = BguCourseCatalogRules.search(catalog, "מבני נתונים")
        assertEquals("202.1.1031", byTitle[0].course.courseCode)
        assertEquals("202.1.0999", byTitle[1].course.courseCode)

        // Department filter restricts strictly
        val psychOnly = BguCourseCatalogRules.search(catalog, "", departmentCode = "101")
        assertEquals(1, psychOnly.size)
        assertEquals("101.1.0018", psychOnly.first().course.courseCode)
    }

    @Test
    fun normalizeDirectCourseCodeHandlesMultipleFormats() {
        assertEquals("202.1.1031", BguCourseCatalogRules.normalizeDirectCourseCode("202.1.1031"))
        assertEquals("202.1.1031", BguCourseCatalogRules.normalizeDirectCourseCode("20211031"))
        assertEquals("202.1.1031", BguCourseCatalogRules.normalizeDirectCourseCode("202-1-1031"))
        assertEquals("202.1.1031", BguCourseCatalogRules.normalizeDirectCourseCode(" 202 1 1031 "))
        assertNull(BguCourseCatalogRules.normalizeDirectCourseCode("202.1"))
        assertNull(BguCourseCatalogRules.normalizeDirectCourseCode("מבני נתונים"))
    }

    @Test
    fun defaultHistoricalTermSkipsUnpublishedFutureSemester() {
        val offered = listOf(
            BguCatalogTerm(2027, 2),
            BguCatalogTerm(2027, 1),
            BguCatalogTerm(2026, 2),
            BguCatalogTerm(2026, 1),
        )
        // Dec 2026 -> latest likely published is 2026-3, so default skips 2027-2 & ongoing 2027-1
        val latestPublished = BguCourseCatalogRules.latestLikelyPublishedTerm(2026, 12)
        assertEquals(BguCatalogTerm(2026, 3), latestPublished)

        val defaultTerm = BguCourseCatalogRules.resolveDefaultHistoricalTerm(offered, latestPublished)
        assertEquals(BguCatalogTerm(2026, 2), defaultTerm)

        // Brand-new course only in 2027-1 falls back to 2027-1
        val brandNew = BguCourseCatalogRules.resolveDefaultHistoricalTerm(
            offeredTerms = listOf(BguCatalogTerm(2027, 1)),
            latestLikelyPublished = latestPublished,
        )
        assertEquals(BguCatalogTerm(2027, 1), brandNew)
    }

    @Test
    fun stepTermFollowsOfferedTermsAndFallsBackChronologically() {
        val offered = listOf(
            BguCatalogTerm(2026, 1),
            BguCatalogTerm(2025, 1),
            BguCatalogTerm(2024, 1),
        )
        assertEquals(
            BguCatalogTerm(2025, 1),
            BguCourseCatalogRules.stepTerm(BguCatalogTerm(2026, 1), delta = -1, offeredTerms = offered),
        )
        assertEquals(
            BguCatalogTerm(2026, 1),
            BguCourseCatalogRules.stepTerm(BguCatalogTerm(2025, 1), delta = 1, offeredTerms = offered),
        )
        // Stepping older past earliest offered falls back chronologically
        assertEquals(
            BguCatalogTerm(2023, 2),
            BguCourseCatalogRules.stepTerm(BguCatalogTerm(2024, 1), delta = -1, offeredTerms = offered),
        )
    }

    @Test
    fun distributionCacheKeyIsolatesBeerShevaAndEilat() {
        val bsKey = Bgu4uRules.buildDistributionCacheKey(
            courseCode = "101.1.0027",
            year = 2026,
            semester = 1,
            kind = DistributionKind.FINAL_ALL,
            institution = 0,
        )
        val eilatKey = Bgu4uRules.buildDistributionCacheKey(
            courseCode = "101.1.0027",
            year = 2026,
            semester = 1,
            kind = DistributionKind.FINAL_ALL,
            institution = 4,
        )
        assertEquals("101.1.0027_2026_1_FINAL_ALL", bsKey)
        assertEquals("101.1.0027_2026_1_FINAL_ALL_ins4", eilatKey)
    }

    @Test
    fun hebrewAcademicYearCoversHistoricalRange2015To2027() {
        assertEquals("תשע\"ה", Bgu4uRules.formatHebrewAcademicYear(2015))
        assertEquals("תשע\"ט", Bgu4uRules.formatHebrewAcademicYear(2019))
        assertEquals("תש\"פ", Bgu4uRules.formatHebrewAcademicYear(2020))
        assertEquals("תשפ\"ו", Bgu4uRules.formatHebrewAcademicYear(2026))
        assertEquals("תשפ\"ז", Bgu4uRules.formatHebrewAcademicYear(2027))
    }

    @Test
    fun campusDetectionParsesPage22AndTranscriptHeaders() {
        assertEquals(BguCampus.EILAT, BguCampus.detectFromInstitutionName("Ben-Gurion University - Eilat Campus"))
        assertEquals(BguCampus.EILAT, BguCampus.detectFromInstitutionName("קמפוס אילת"))
        assertEquals(BguCampus.BEER_SHEVA, BguCampus.detectFromInstitutionName("Ben-Gurion University Of The Negev"))
        assertNull(BguCampus.detectFromInstitutionName("Unknown College"))

        val page22HtmlEilat = """
            <input type="hidden" id="P22_INSTITUTION" name="P22_INSTITUTION" value="4" />
        """.trimIndent()
        assertEquals(4, Bgu4uParsers.extractPage22Institution(page22HtmlEilat))

        val page22ScriptFallback = """
            <script>window.open('https://reports4u22.bgu.ac.il/GeneratePDF.php?server=x/out_institution=0/p_key=ABCDEF1234567890');</script>
        """.trimIndent()
        assertEquals(0, Bgu4uParsers.extractPage22Institution(page22ScriptFallback))

        val engTranscript = """
            Ben-Gurion University of the Negev 30/12/26 11:00:00
            Institution: Ben-Gurion University Of The Negev - Eilat
            Department: 101 Psychology Degree: .B.A in Psychology
            2026 - 1 1 101.1.0027 Experimental Psychology Dr. A. Example Lecture 88 4 4
            Credits: 4 Total Average: 88.00
        """.trimIndent()
        val parsed = Bgu4uPdfParsers.parseEnglishTranscriptText(engTranscript)
        assertEquals(BguCampus.EILAT, BguCampus.detectFromInstitutionName(parsed.institutionName))
    }

    @Test
    fun selectFresherCatalogPrefersNewerMaxYearOrDate() {
        val older = sampleCatalog().copy(maxYear = 2026, generatedAt = "2026-10-01")
        val newer = sampleCatalog().copy(maxYear = 2027, generatedAt = "2026-12-31")
        assertEquals(newer, BguCourseCatalogRepository.selectFresherCatalog(cached = older, bundled = newer))
        assertEquals(newer, BguCourseCatalogRepository.selectFresherCatalog(cached = newer, bundled = older))
    }

    @Test
    fun parseGzipAndPlainStreamBothWork() {
        val raw = """
            {"v":1,"campus":4,"generatedAt":"2026-12-31","minYear":2015,"maxYear":2027,"depts":{"101":"פסיכולוגיה"},"courses":[{"c":"101.1.0027","n":"פסיכולוגיה ניסויית","t":[20261]}]}
        """.trimIndent()
        val gz = ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { it.write(raw.toByteArray(Charsets.UTF_8)) }
            out.toByteArray()
        }
        val parsedGz = BguCourseCatalogParser.parseGzip(gz, BguCampus.EILAT)
        assertEquals(BguCampus.EILAT, parsedGz.campus)
        assertEquals(1, parsedGz.courses.size)
        assertEquals("101.1.0027", parsedGz.courses.first().courseCode)

        // Plain uncompressed UTF-8 stream (mirrors Android AAPT2 unpacking `.json.gz` -> `.json`)
        val parsedPlain = BguCourseCatalogParser.parseStream(
            raw.toByteArray(Charsets.UTF_8).inputStream(),
            BguCampus.EILAT,
        )
        assertEquals(BguCampus.EILAT, parsedPlain.campus)
        assertEquals("101.1.0027", parsedPlain.courses.first().courseCode)
    }

    @Test
    fun returningToPendingEnrolledSemesterRestoresMidtermCohortAndExamGradeType() {
        val midterm1 = DistributionCohortOption.midterm(1, "בוחן 1")
        val pendingCourse = Bgu4uCourseCardModel(
            entity = Bgu4uCourseRecordEntity(
                id = "2027_1_232.1.2081",
                degreeCode = "1",
                year = 2027,
                semester = 1,
                rowOrder = 0,
                courseCode = "232.1.2081",
                courseNumber8 = "23212081",
                groupNumber = "1",
                titleHe = "תכנות מערכות עתירות ביצועים",
                titleEn = "HPC",
                lecturerHe = "",
                lecturerEn = "",
                courseType = "Lecture",
                gradeRaw = "====",
                numericGrade = null,
                gradeStatus = Bgu4uGradeStatus.PENDING.name,
                credits = 5.0,
                hours = 5.0,
                moedGradesJson = "[]",
                lastSyncedAt = 1L,
            ),
            displayTitle = "תכנות מערכות עתירות ביצועים",
            displayLecturer = "",
            status = Bgu4uGradeStatus.PENDING,
            moedGrades = emptyList(),
            sittingChips = emptyList(),
            matchedCourse = null,
            matchedGezerExams = emptyList(),
        )

        // Switching from historical 2026-1 (ALL / FINAL) back to ongoing 2027-1 (only בוחן 1)
        val (cohort, gradeType) = Bgu4uViewModel.resolveCohortAndGradeTypeForTermSwitch(
            enrolledForTerm = pendingCourse,
            cohorts = listOf(midterm1),
            previousCohort = DistributionCohortOption.ALL,
            previousGradeType = DistributionGradeType.FINAL,
        )
        assertEquals(midterm1, cohort)
        assertEquals(DistributionGradeType.EXAM, gradeType)

        // Switching from ongoing 2027-1 (בוחן 1 / EXAM) to historical 2026-1 resets to ALL / FINAL
        val (histCohort, histType) = Bgu4uViewModel.resolveCohortAndGradeTypeForTermSwitch(
            enrolledForTerm = null,
            cohorts = listOf(
                DistributionCohortOption.ALL,
                DistributionCohortOption.MOED_A,
                DistributionCohortOption.MOED_B,
            ),
            previousCohort = midterm1,
            previousGradeType = DistributionGradeType.EXAM,
        )
        assertEquals(DistributionCohortOption.ALL, histCohort)
        assertEquals(DistributionGradeType.FINAL, histType)
    }

    @Test
    fun multiYearSeasonDiscoveryDefaultsToSameSemesterAndPaginates() {
        val latest = BguCatalogTerm(2026, 2)

        // 1. Single-season course (א' only) -> no redundant season filter
        val semAOnly = listOf(
            BguCatalogTerm(2026, 1),
            BguCatalogTerm(2025, 1),
            BguCatalogTerm(2024, 1),
        )
        assertEquals(
            listOf(1),
            BguCourseCatalogRules.availableComparisonSeasons(semAOnly, latest, BguCatalogTerm(2026, 1)),
        )
        assertNull(
            BguCourseCatalogRules.resolveDefaultComparisonSeason(semAOnly, BguCatalogTerm(2026, 1), latest),
        )

        // 2. Two-season course (א' + ב') -> defaults to active semester, omits קיץ
        val semAB = listOf(
            BguCatalogTerm(2026, 1),
            BguCatalogTerm(2025, 2),
            BguCatalogTerm(2025, 1),
            BguCatalogTerm(2024, 2),
            BguCatalogTerm(2024, 1),
            BguCatalogTerm(2023, 1),
            BguCatalogTerm(2022, 1),
            BguCatalogTerm(2021, 1),
        )
        assertEquals(
            listOf(1, 2),
            BguCourseCatalogRules.availableComparisonSeasons(semAB, latest, BguCatalogTerm(2026, 1)),
        )
        assertEquals(
            1,
            BguCourseCatalogRules.resolveDefaultComparisonSeason(semAB, BguCatalogTerm(2026, 1), latest),
        )
        assertEquals(
            2,
            BguCourseCatalogRules.resolveDefaultComparisonSeason(semAB, BguCatalogTerm(2025, 2), latest),
        )

        val firstPage = BguCourseCatalogRules.selectMultiYearComparisonTermsWithTotal(
            offeredTerms = semAB,
            activeTerm = BguCatalogTerm(2026, 1),
            latestLikelyPublished = latest,
            seasonFilter = 1,
            maxTerms = 5,
        )
        assertEquals(5, firstPage.terms.size)
        assertEquals(6, firstPage.totalMatchingCount)
        assertTrue(firstPage.terms.all { it.semester == 1 })

        // 3. Three-season course (א' + ב' + קיץ) with a one-off קיץ falls back to All semesters
        val withOneSummer = semAB + BguCatalogTerm(2025, 3)
        assertEquals(
            listOf(1, 2, 3),
            BguCourseCatalogRules.availableComparisonSeasons(withOneSummer, latest, BguCatalogTerm(2025, 3)),
        )
        assertNull(
            BguCourseCatalogRules.resolveDefaultComparisonSeason(withOneSummer, BguCatalogTerm(2025, 3), latest),
        )
        // With >= 2 summers, viewing קיץ defaults to קיץ
        val withTwoSummers = withOneSummer + BguCatalogTerm(2024, 3)
        assertEquals(
            3,
            BguCourseCatalogRules.resolveDefaultComparisonSeason(withTwoSummers, BguCatalogTerm(2025, 3), latest),
        )
    }
}

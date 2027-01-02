package com.betterbgu.app.core.bgu4u

import android.content.Context
import androidx.room.withTransaction
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uGradeDistributionEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.bgu4u.Bgu4uClient
import com.betterbgu.app.core.network.bgu4u.Bgu4uDistributionTerm
import com.betterbgu.app.core.network.bgu4u.Bgu4uPdfParsers
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.Bgu4uTranscriptReport
import com.betterbgu.app.core.network.bgu4u.ParsedPage22ExamRow
import com.betterbgu.app.core.network.bgu4u.PdfTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class Bgu4uSyncResult(
    val courseCount: Int,
    val officialGpa: Double?,
    val officialCredits: Double?,
)

/**
 * Single source of truth for BGU4U academic records, transcripts, and grade distributions.
 *
 * Syncs all semesters + credits + moed grades in 1-2 requests (`SCRRE31W` + `SCRR031W`) and
 * loads course grade distributions on demand from both:
 * - Official Registrar PDFs (`SCRR016w`: Final Course Grade for All Examinees / Moed A / Moed B)
 * - Lecturer Page 22 -> Page 35 JSON (Raw Exam/Assignment Grade & Lecturer Final Grade per moed)
 */
class Bgu4uRepository(
    private val database: AppDatabase,
    private val client: Bgu4uClient,
    private val pdfTextExtractor: PdfTextExtractor,
    private val pdfManager: Bgu4uPdfManager,
    private val onCampusDetected: suspend (BguCampus) -> Unit = {},
) {
    private val dao = database.bgu4uDao()
    private val page22RowsCache = ConcurrentHashMap<String, List<ParsedPage22ExamRow>>()

    fun getCachedPage22Sittings(
        courseCode: String,
        year: Int,
        semester: Int,
        institution: Int = 0,
    ): List<ParsedPage22ExamRow>? = page22RowsCache[page22Key(courseCode, year, semester, institution)]

    fun getCachedPage22SittingGrade(
        courseCode: String,
        year: Int,
        semester: Int,
        sittingType: Bgu4uSittingType,
        midtermNumber: Int? = null,
        institution: Int = 0,
    ): Double? {
        val rows = page22RowsCache[page22Key(courseCode, year, semester, institution)] ?: return null
        return findMatchingPage22Row(rows, sittingType, midtermNumber)?.examGrade
    }

    suspend fun fetchPage22Sittings(
        courseCode: String,
        year: Int,
        semester: Int,
        institution: Int = 0,
        forceRefresh: Boolean = false,
    ): Result<List<ParsedPage22ExamRow>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            loadOrFetchPage22Rows(courseCode, year, semester, institution, forceRefresh)
        }
    }

    fun observePrimarySummary(): Flow<Bgu4uTranscriptSummaryEntity?> = dao.observePrimarySummary()

    fun observeAllCourses(): Flow<List<Bgu4uCourseRecordEntity>> = dao.observeAllCourses()

    fun observeDistributionsForCourse(
        courseCode: String,
        year: Int,
        semester: Int,
    ): Flow<List<Bgu4uGradeDistributionEntity>> =
        dao.observeDistributionsForCourse(courseCode, year, semester)

    fun clearSession() {
        client.clearSession()
    }

    /**
     * Fetches English (`SCRRE31W`, `p_terms=1`) and Hebrew (`SCRR031W`, `p_terms=0`) academic
     * transcripts in parallel, parses structured grades/credits/moeds/GPA from English and
     * overlays official Hebrew course & lecturer titles by exact course code.
     */
    suspend fun syncTranscriptAndGrades(forceRelogin: Boolean = false): Result<Bgu4uSyncResult> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                if (forceRelogin) {
                    client.clearSession()
                }
                val session = client.ensureSession()
            val degreeCode = session.degrees.firstOrNull()?.code ?: "1"

            val (engBytes, hebBytes) = coroutineScope {
                val engDeferred = async {
                    client.fetchTranscriptPdfBytes(
                        report = Bgu4uTranscriptReport.ENGLISH,
                        includeMoeds = true,
                        degreeCode = degreeCode,
                    )
                }
                val hebDeferred = async {
                    runCatchingCancellable {
                        client.fetchTranscriptPdfBytes(
                            report = Bgu4uTranscriptReport.HEBREW,
                            includeMoeds = false,
                            degreeCode = degreeCode,
                        )
                    }.getOrNull()
                }
                engDeferred.await() to hebDeferred.await()
            }

            // Cache both PDFs so one-tap Transcript PDF open works immediately
            pdfManager.saveTranscriptPdf(Bgu4uTranscriptReport.ENGLISH, includeMoeds = true, bytes = engBytes)
            if (hebBytes != null) {
                pdfManager.saveTranscriptPdf(Bgu4uTranscriptReport.HEBREW, includeMoeds = false, bytes = hebBytes)
            }

            val engText = pdfTextExtractor.extractText(engBytes)
            val parsedTranscript = Bgu4uPdfParsers.parseEnglishTranscriptText(engText)

            val hebOverlay = hebBytes?.let { bytes ->
                runCatchingCancellable {
                    Bgu4uPdfParsers.parseHebrewTranscriptTitles(pdfTextExtractor.extractText(bytes))
                }.getOrNull()
            }

            val detectedCampus = BguCampus.detectFromInstitutionName(parsedTranscript.institutionName)
                ?: BguCampus.detectFromInstitutionName(hebOverlay?.institutionNameHe)
                ?: session.institutionCode?.takeIf { it == 0 || it == 4 }?.let(BguCampus::fromInstitutionCode)
            if (detectedCampus != null) {
                runCatchingCancellable { onCampusDetected(detectedCampus) }
            }

            val nowMs = System.currentTimeMillis()
            val summaryEntity = Bgu4uTranscriptSummaryEntity(
                degreeCode = degreeCode,
                degreeTitleHe = hebOverlay?.degreeTitleHe,
                degreeTitleEn = parsedTranscript.degreeTitleEn,
                departmentName = parsedTranscript.departmentName,
                officialGpa = parsedTranscript.officialGpa,
                officialCredits = parsedTranscript.officialCredits,
                lastSyncedAt = nowMs,
            )

            val seenKeyCounts = HashMap<String, Int>()
            val courseEntities = parsedTranscript.courses.mapIndexed { idx, course ->
                val baseKey = "${course.year}_${course.semester}_${course.courseCode}"
                val occurrence = seenKeyCounts[baseKey] ?: 0
                seenKeyCounts[baseKey] = occurrence + 1

                val hebMeta = hebOverlay?.coursesByCode?.get(course.courseCode)
                Bgu4uCourseRecordEntity(
                    id = Bgu4uRules.buildCourseRecordId(course.year, course.semester, course.courseCode, occurrence),
                    degreeCode = degreeCode,
                    year = course.year,
                    semester = course.semester,
                    rowOrder = idx,
                    courseCode = course.courseCode,
                    courseNumber8 = Bgu4uRules.toCourseNumber8(course.courseCode),
                    groupNumber = course.groupNumber,
                    titleHe = hebMeta?.titleHe?.takeIf { it.isNotBlank() },
                    titleEn = course.titleEn,
                    lecturerHe = hebMeta?.lecturerHe?.takeIf { it.isNotBlank() },
                    lecturerEn = course.lecturerEn,
                    courseType = course.courseType,
                    gradeRaw = course.gradeRaw,
                    numericGrade = course.numericGrade,
                    gradeStatus = course.status.name,
                    credits = course.credits,
                    hours = course.hours,
                    moedGradesJson = Bgu4uRules.encodeMoedGrades(course.moedGrades),
                    lastSyncedAt = nowMs,
                )
            }

            val previousCourses = dao.getAllCoursesOnce()
            val changedTerms = Bgu4uRules.findChangedCourseTerms(
                previous = previousCourses,
                incoming = courseEntities,
            )
            val existingWhatIfOverrides = database.whatIfDao().getAllOverridesOnce()
            val overrideReconciliation = WhatIfCalculatorRules.reconcileOverridesForPublishedGrades(
                previousCourses = previousCourses,
                incomingCourses = courseEntities,
                existingOverrides = existingWhatIfOverrides,
                nowMs = nowMs,
            )

            database.withTransaction {
                dao.clearSummaries()
                dao.upsertSummary(summaryEntity)
                dao.clearCourses()
                dao.upsertAllCourses(courseEntities)
                for ((courseCode, year, semester) in changedTerms) {
                    dao.deleteDistributionsForCourseTerm(courseCode, year, semester)
                }
                if (overrideReconciliation.overridesToUpsert.isNotEmpty()) {
                    database.whatIfDao().upsertAllOverrides(overrideReconciliation.overridesToUpsert)
                }
                for (deleteId in overrideReconciliation.overrideIdsToDelete) {
                    database.whatIfDao().deleteOverride(deleteId)
                }
            }

            for ((courseCode, year, semester) in changedTerms) {
                evictPage22CacheForCourseTerm(courseCode, year, semester)
                pdfManager.deleteDistributionPdfsForCourseTerm(courseCode, year, semester)
            }

            Bgu4uSyncResult(
                courseCount = courseEntities.size,
                officialGpa = summaryEntity.officialGpa,
                officialCredits = summaryEntity.officialCredits,
            )
        }
    }

    /**
     * Fetches and caches an Official Registrar Final Course Grade distribution (`SCRR016w` PDF)
     * for [courseCode], [year], [semester], and [term] (`ALL`, `MOED_A`, `MOED_B`).
     * Returns `null` if no distribution exists for that term (e.g., blank 1,910-byte PDF).
     */
    suspend fun fetchRegistrarDistribution(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int = 0,
        allowLecturerFallback: Boolean = true,
        forceRefresh: Boolean = false,
    ): Result<Bgu4uGradeDistributionEntity?> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val kind = when (term) {
                Bgu4uDistributionTerm.ALL -> DistributionKind.FINAL_ALL
                Bgu4uDistributionTerm.MOED_A -> DistributionKind.FINAL_MOED_A
                Bgu4uDistributionTerm.MOED_B -> DistributionKind.FINAL_MOED_B
                Bgu4uDistributionTerm.MOED_C -> DistributionKind.FINAL_MOED_C
                Bgu4uDistributionTerm.MOED_D -> DistributionKind.FINAL_MOED_D
            }
            val cacheKey = Bgu4uRules.buildDistributionCacheKey(
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = kind,
                institution = institution,
            )
            if (!forceRefresh) {
                dao.getDistribution(cacheKey)?.let { cached ->
                    return@runCatchingCancellable cached
                }
            }

            val pdfBytes = client.fetchRegistrarDistributionPdfBytes(
                courseCode = courseCode,
                year = year,
                semester = semester,
                term = term,
                institution = institution,
            )
            if (pdfBytes != null) {
                val extractedText = pdfTextExtractor.extractText(pdfBytes)
                val parsed = Bgu4uPdfParsers.parseDistributionPdfText(extractedText)
                if (parsed != null) {
                    if (forceRefresh) {
                        pdfManager.deleteDistributionPdf(courseCode, year, semester, term, institution)
                    }
                    // Only save the raw Registrar PDF on disk when the user explicitly opens or
                    // shares the PDF; browsing histograms & multi-year comparisons stay Room-only.
                    val preservedLocalPdf = if (forceRefresh) {
                        null
                    } else {
                        pdfManager
                            .getValidCachedFile(dao.getDistribution(cacheKey)?.localPdfPath)
                            ?.absolutePath
                    }
                    val entity = Bgu4uGradeDistributionEntity(
                        cacheKey = cacheKey,
                        courseCode = courseCode,
                        year = year,
                        semester = semester,
                        kind = kind.name,
                        source = DistributionSource.REGISTRAR_PDF.name,
                        displayTitle = kind.displayTitleHe,
                        sourceSubtitle = kind.sourceSubtitleHe,
                        bucketsJson = Bgu4uRules.encodeBuckets(parsed.buckets),
                        totalExaminees = parsed.totalExaminees,
                        mean = parsed.mean,
                        stdDev = parsed.stdDev,
                        examDate = null,
                        dataDate = null,
                        localPdfPath = preservedLocalPdf,
                        fetchedAt = System.currentTimeMillis(),
                    )
                    dao.upsertDistribution(entity)
                    return@runCatchingCancellable entity
                }
            }

            if (!allowLecturerFallback) return@runCatchingCancellable null

            // For Moed C / D, fall back to Page 22 -> Page 35 P35_TYPE=2 (lecturer final grade)
            // if the Registrar PDF report does not publish that term.
            val fallbackSittingType = when (term) {
                Bgu4uDistributionTerm.MOED_C -> Bgu4uSittingType.MOED_C
                Bgu4uDistributionTerm.MOED_D -> Bgu4uSittingType.MOED_D
                else -> null
            } ?: return@runCatchingCancellable null

            val lecturerKind = if (fallbackSittingType == Bgu4uSittingType.MOED_D) {
                DistributionKind.LECTURER_FINAL_MOED_D
            } else {
                DistributionKind.LECTURER_FINAL_MOED_C
            }
            val lecturerCacheKey = Bgu4uRules.buildDistributionCacheKey(
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = lecturerKind,
                institution = institution,
            )
            if (!forceRefresh) {
                dao.getDistribution(lecturerCacheKey)?.let { cached ->
                    return@runCatchingCancellable cached
                }
            }

            val rows = loadOrFetchPage22Rows(courseCode, year, semester, institution, forceRefresh)
            val matchingRow = findMatchingPage22Row(rows, fallbackSittingType, midtermNumber = null)
                ?: return@runCatchingCancellable null
            val distId = matchingRow.finalDistributionId
                ?: matchingRow.examDistributionId
                ?: matchingRow.hiddenDistributionId
                ?: return@runCatchingCancellable null
            val parsed = client.fetchPage35Distribution(
                examId = distId,
                type = 2,
                courseCode = courseCode,
                year = year,
                semester = semester,
                termLabel = matchingRow.moedLabel,
            ) ?: return@runCatchingCancellable null

            val entity = Bgu4uGradeDistributionEntity(
                cacheKey = lecturerCacheKey,
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = lecturerKind.name,
                source = DistributionSource.LECTURER_JSON.name,
                displayTitle = lecturerKind.displayTitleHe,
                sourceSubtitle = lecturerKind.sourceSubtitleHe,
                bucketsJson = Bgu4uRules.encodeBuckets(parsed.buckets),
                totalExaminees = parsed.totalExaminees,
                mean = parsed.mean,
                stdDev = parsed.stdDev,
                examDate = parsed.examDate ?: matchingRow.examDate,
                dataDate = parsed.dataDate,
                localPdfPath = null,
                fetchedAt = System.currentTimeMillis(),
            )
            dao.upsertDistribution(entity)
            entity
        }
    }

    /**
     * Fetches Lecturer-reported raw exam/midterm grade (`P35_TYPE=1`) distributions for
     * [sittingType] (`MOED_A`, `MOED_B`, `MOED_C`, `MOED_D`, or `MIDTERM` with optional
     * [midtermNumber]) via Page 22 (`table#my_published_grades` -> `DAEvent`) -> Page 35 JET JSON.
     */
    suspend fun fetchLecturerExamDistribution(
        courseCode: String,
        year: Int,
        semester: Int,
        sittingType: Bgu4uSittingType,
        midtermNumber: Int? = null,
        customLabelHe: String? = null,
        institution: Int = 0,
        forceRefresh: Boolean = false,
    ): Result<Bgu4uGradeDistributionEntity?> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val kind = when (sittingType) {
                Bgu4uSittingType.MOED_A -> DistributionKind.EXAM_MOED_A
                Bgu4uSittingType.MOED_B -> DistributionKind.EXAM_MOED_B
                Bgu4uSittingType.MOED_C -> DistributionKind.EXAM_MOED_C
                Bgu4uSittingType.MOED_D -> DistributionKind.EXAM_MOED_D
                Bgu4uSittingType.MIDTERM -> DistributionKind.EXAM_MIDTERM
                Bgu4uSittingType.OTHER -> DistributionKind.EXAM_MOED_A
            }
            val qualifier = if (sittingType == Bgu4uSittingType.MIDTERM) {
                "m${midtermNumber ?: 0}"
            } else {
                null
            }
            val cacheKey = Bgu4uRules.buildDistributionCacheKey(
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = kind,
                qualifier = qualifier,
                institution = institution,
            )
            if (!forceRefresh) {
                dao.getDistribution(cacheKey)?.let { cached ->
                    return@runCatchingCancellable cached
                }
            }

            val page22Rows = loadOrFetchPage22Rows(courseCode, year, semester, institution, forceRefresh)
            val matchingRow = findMatchingPage22Row(page22Rows, sittingType, midtermNumber)
                ?: return@runCatchingCancellable null
            // Some courses hide the column-5 (exam) link on Page 22 even though Page 35 serves
            // P35_TYPE=1 for the exact same sitting ID shown in column 6 (P35_TYPE=2) or in a hidden anchor.
            val examDistId = matchingRow.examDistributionId
                ?: matchingRow.finalDistributionId
                ?: matchingRow.hiddenDistributionId
                ?: return@runCatchingCancellable null

            val parsed = client.fetchPage35Distribution(
                examId = examDistId,
                type = 1,
                courseCode = courseCode,
                year = year,
                semester = semester,
                termLabel = matchingRow.moedLabel,
            ) ?: return@runCatchingCancellable null

            val resolvedTitle = if (sittingType == Bgu4uSittingType.MIDTERM && !customLabelHe.isNullOrBlank()) {
                "ציון בחינה · $customLabelHe"
            } else {
                kind.displayTitleHe
            }
            val entity = Bgu4uGradeDistributionEntity(
                cacheKey = cacheKey,
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = kind.name,
                source = DistributionSource.LECTURER_JSON.name,
                displayTitle = resolvedTitle,
                sourceSubtitle = kind.sourceSubtitleHe,
                bucketsJson = Bgu4uRules.encodeBuckets(parsed.buckets),
                totalExaminees = parsed.totalExaminees,
                mean = parsed.mean,
                stdDev = parsed.stdDev,
                examDate = parsed.examDate ?: matchingRow.examDate,
                dataDate = parsed.dataDate,
                localPdfPath = null,
                fetchedAt = System.currentTimeMillis(),
            )
            dao.upsertDistribution(entity)
            entity
        }
    }

    private fun page22Key(courseCode: String, year: Int, semester: Int, institution: Int): String {
        return if (institution == 0) "${courseCode}_${year}_${semester}" else "${courseCode}_${year}_${semester}_ins$institution"
    }

    private suspend fun loadOrFetchPage22Rows(
        courseCode: String,
        year: Int,
        semester: Int,
        institution: Int,
        forceRefresh: Boolean,
    ): List<ParsedPage22ExamRow> {
        val page22CacheKey = page22Key(courseCode, year, semester, institution)
        if (!forceRefresh) {
            page22RowsCache[page22CacheKey]?.let { return it }
        }
        val fetched = client.fetchPage22ExamRows(
            courseCode = courseCode,
            year = year,
            semester = semester,
            institution = institution,
        )
        if (fetched.isNotEmpty()) {
            page22RowsCache[page22CacheKey] = fetched
        }
        return fetched
    }

    private fun findMatchingPage22Row(
        rows: List<ParsedPage22ExamRow>,
        sittingType: Bgu4uSittingType,
        midtermNumber: Int?,
    ): ParsedPage22ExamRow? {
        if (sittingType == Bgu4uSittingType.MIDTERM) {
            val midterms = rows.filter { it.sittingType == Bgu4uSittingType.MIDTERM }
            if (midterms.isEmpty()) return null
            if (midtermNumber != null) {
                midterms.firstOrNull { it.midtermNumber == midtermNumber }?.let { return it }
                if (midtermNumber in 1..midterms.size) {
                    return midterms[midtermNumber - 1]
                }
            }
            return midterms.firstOrNull()
        }
        return rows.firstOrNull { it.sittingType == sittingType }
    }

    private suspend fun ensureRegistrarDistributionPdfFile(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int,
    ): File {
        val kind = when (term) {
            Bgu4uDistributionTerm.ALL -> DistributionKind.FINAL_ALL
            Bgu4uDistributionTerm.MOED_A -> DistributionKind.FINAL_MOED_A
            Bgu4uDistributionTerm.MOED_B -> DistributionKind.FINAL_MOED_B
            Bgu4uDistributionTerm.MOED_C -> DistributionKind.FINAL_MOED_C
            Bgu4uDistributionTerm.MOED_D -> DistributionKind.FINAL_MOED_D
        }
        val cacheKey = Bgu4uRules.buildDistributionCacheKey(
            courseCode = courseCode,
            year = year,
            semester = semester,
            kind = kind,
            institution = institution,
        )
        val existing = dao.getDistribution(cacheKey)
        val cachedFile = pdfManager.getValidCachedFile(existing?.localPdfPath)
            ?: pdfManager.getValidCachedFile(
                pdfManager.distributionPdfFile(courseCode, year, semester, term, institution).absolutePath,
            )
        if (cachedFile != null) return cachedFile

        val bytes = client.fetchRegistrarDistributionPdfBytes(courseCode, year, semester, term, institution)
            ?: throw IOException("לא קיים דוח התפלגות רשמי עבור מועד זה")
        val saved = pdfManager.saveDistributionPdf(courseCode, year, semester, term, bytes, institution)
        if (existing != null) {
            dao.upsertDistribution(existing.copy(localPdfPath = saved.absolutePath))
        }
        return saved
    }

    suspend fun openRegistrarDistributionPdf(
        activityContext: Context,
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int = 0,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val file = ensureRegistrarDistributionPdfFile(courseCode, year, semester, term, institution)
            pdfManager.openPdf(activityContext, file)
            file
        }
    }

    suspend fun shareRegistrarDistributionPdf(
        activityContext: Context,
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        title: String,
        institution: Int = 0,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val file = ensureRegistrarDistributionPdfFile(courseCode, year, semester, term, institution)
            pdfManager.sharePdf(activityContext, file, title)
            file
        }
    }

    suspend fun shareDistributionImage(
        activityContext: Context,
        payload: DistributionSharePayload,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val pngBytes = Bgu4uDistributionShareRenderer.renderPngBytes(payload)
            pdfManager.saveAndShareDistributionPng(
                activityContext = activityContext,
                pngBytes = pngBytes,
            )
        }
    }

    suspend fun exportTranscriptPdf(
        activityContext: Context,
        report: Bgu4uTranscriptReport,
        includeMoeds: Boolean,
        share: Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val summary = dao.getPrimarySummaryOnce()
            val degreeCode = summary?.degreeCode?.ifBlank { "1" } ?: "1"
            val bytes = client.fetchTranscriptPdfBytes(
                report = report,
                includeMoeds = includeMoeds,
                degreeCode = degreeCode,
            )
            val file = pdfManager.saveTranscriptPdf(report = report, includeMoeds = includeMoeds, bytes = bytes)
            val title = if (report == Bgu4uTranscriptReport.HEBREW) "גיליון ציונים (עברית)" else "Academic Transcript (English)"
            if (share) {
                pdfManager.sharePdf(activityContext, file, title)
            } else {
                pdfManager.openPdf(activityContext, file)
            }
            file
        }
    }

    /**
     * Invalidates cached Room distributions, disk Registrar PDFs, and Page 22 sittings for a
     * specific `(courseCode, year, semester)` — called when a grade changes on BGU4U or Gezer.
     */
    suspend fun invalidateDistributionsForCourseTerm(
        courseCode: String,
        year: Int,
        semester: Int,
    ) = withContext(Dispatchers.IO) {
        if (courseCode.isBlank() || year <= 0 || semester <= 0) return@withContext
        evictPage22CacheForCourseTerm(courseCode, year, semester)
        dao.deleteDistributionsForCourseTerm(courseCode, year, semester)
        pdfManager.deleteDistributionPdfsForCourseTerm(courseCode, year, semester)
    }

    private fun evictPage22CacheForCourseTerm(
        courseCode: String,
        year: Int,
        semester: Int,
    ) {
        val basePrefix = "${courseCode}_${year}_${semester}"
        page22RowsCache.keys.removeAll { key ->
            key == basePrefix || key.startsWith("${basePrefix}_ins")
        }
    }

    suspend fun clearAllLocalData() {
        page22RowsCache.clear()
        client.clearSession()
        pdfManager.clearAllBgu4uPdfs()
        database.withTransaction {
            dao.clearSummaries()
            dao.clearCourses()
            dao.clearDistributions()
            database.whatIfDao().clearOverrides()
        }
    }
}

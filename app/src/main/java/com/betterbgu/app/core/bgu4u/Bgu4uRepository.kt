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
) {
    private val dao = database.bgu4uDao()
    private val page22RowsCache = ConcurrentHashMap<String, List<ParsedPage22ExamRow>>()

    fun getCachedPage22ExamGrade(
        courseCode: String,
        year: Int,
        semester: Int,
        moedNumber: Int,
    ): Double? {
        val rows = page22RowsCache["${courseCode}_${year}_${semester}"] ?: return null
        return rows.firstOrNull { it.moedNumber == moedNumber }?.examGrade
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

            database.withTransaction {
                dao.clearSummaries()
                dao.upsertSummary(summaryEntity)
                dao.clearCourses()
                dao.upsertAllCourses(courseEntities)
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
        forceRefresh: Boolean = false,
    ): Result<Bgu4uGradeDistributionEntity?> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val kind = when (term) {
                Bgu4uDistributionTerm.ALL -> DistributionKind.FINAL_ALL
                Bgu4uDistributionTerm.MOED_A -> DistributionKind.FINAL_MOED_A
                Bgu4uDistributionTerm.MOED_B -> DistributionKind.FINAL_MOED_B
            }
            val cacheKey = Bgu4uRules.buildDistributionCacheKey(courseCode, year, semester, kind)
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
            ) ?: return@runCatchingCancellable null

            val savedFile = pdfManager.saveDistributionPdf(
                courseCode = courseCode,
                year = year,
                semester = semester,
                term = term,
                bytes = pdfBytes,
            )
            val extractedText = pdfTextExtractor.extractText(pdfBytes)
            val parsed = Bgu4uPdfParsers.parseDistributionPdfText(extractedText)
                ?: return@runCatchingCancellable null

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
                localPdfPath = savedFile.absolutePath,
                fetchedAt = System.currentTimeMillis(),
            )
            dao.upsertDistribution(entity)
            entity
        }
    }

    /**
     * Fetches Lecturer-reported raw exam grade (`P35_TYPE=1`) and optional lecturer final grade
     * (`P35_TYPE=2`) distributions for [courseCode], [year], [semester], and [moedNumber] (`1` or `2`)
     * via Page 22 (`table#my_published_grades` -> `DAEvent`) -> Page 35 Oracle JET JSON.
     */
    suspend fun fetchLecturerExamDistribution(
        courseCode: String,
        year: Int,
        semester: Int,
        moedNumber: Int,
        forceRefresh: Boolean = false,
    ): Result<Bgu4uGradeDistributionEntity?> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val kind = if (moedNumber == 2) DistributionKind.EXAM_MOED_B else DistributionKind.EXAM_MOED_A
            val cacheKey = Bgu4uRules.buildDistributionCacheKey(courseCode, year, semester, kind)
            if (!forceRefresh) {
                dao.getDistribution(cacheKey)?.let { cached ->
                    return@runCatchingCancellable cached
                }
            }

            val page22CacheKey = "${courseCode}_${year}_${semester}"
            val page22Rows: List<ParsedPage22ExamRow> =
                if (!forceRefresh) {
                    page22RowsCache[page22CacheKey]
                } else {
                    null
                } ?: client.fetchPage22ExamRows(
                    courseCode = courseCode,
                    year = year,
                    semester = semester,
                ).also { fetched ->
                    if (fetched.isNotEmpty()) {
                        page22RowsCache[page22CacheKey] = fetched
                    }
                }
            val matchingRow = page22Rows.firstOrNull { it.moedNumber == moedNumber }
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

            val entity = Bgu4uGradeDistributionEntity(
                cacheKey = cacheKey,
                courseCode = courseCode,
                year = year,
                semester = semester,
                kind = kind.name,
                source = DistributionSource.LECTURER_JSON.name,
                displayTitle = kind.displayTitleHe,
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

    suspend fun openRegistrarDistributionPdf(
        activityContext: Context,
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val kind = when (term) {
                Bgu4uDistributionTerm.ALL -> DistributionKind.FINAL_ALL
                Bgu4uDistributionTerm.MOED_A -> DistributionKind.FINAL_MOED_A
                Bgu4uDistributionTerm.MOED_B -> DistributionKind.FINAL_MOED_B
            }
            val cacheKey = Bgu4uRules.buildDistributionCacheKey(courseCode, year, semester, kind)
            val cachedFile = pdfManager.getValidCachedFile(dao.getDistribution(cacheKey)?.localPdfPath)
            val file = cachedFile ?: run {
                val bytes = client.fetchRegistrarDistributionPdfBytes(courseCode, year, semester, term)
                    ?: throw IOException("לא קיים דוח התפלגות רשמי עבור מועד זה")
                pdfManager.saveDistributionPdf(courseCode, year, semester, term, bytes)
            }
            pdfManager.openPdf(activityContext, file)
            file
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

    suspend fun clearAllLocalData() {
        page22RowsCache.clear()
        client.clearSession()
        pdfManager.clearAllBgu4uPdfs()
        database.withTransaction {
            dao.clearSummaries()
            dao.clearCourses()
            dao.clearDistributions()
        }
    }
}

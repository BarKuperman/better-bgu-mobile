package com.betterbgu.app.core.exams

import androidx.room.withTransaction
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.gezer.GezerClient
import com.betterbgu.app.core.network.gezer.ParsedGezerSemester
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single source of truth for BGU Gezer exam schedule, grades, and scanned PDFs.
 * Backed by Room (`exam_records`) for instant offline display with transactional refreshes
 * that preserve verified local PDF cache paths.
 */
class GezerRepository(
    private val database: AppDatabase,
    private val gezerClient: GezerClient,
    private val pdfManager: GezerExamPdfManager,
    private val credentialProvider: CredentialProvider,
    private val onIdCleared: suspend () -> Unit = {},
) {
    private val examDao = database.examDao()

    fun observeExams(): Flow<List<ExamRecordEntity>> = examDao.observeAll()

    suspend fun connectWithIdAndSync(
        candidateId: String,
        includeHistory: Boolean = true,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val trimmedId = candidateId.trim()
            val recentSemesters = gezerClient.verifyIdAndFetchRecent(trimmedId)
            val historicalSemesters = if (includeHistory) {
                runCatchingCancellable {
                    gezerClient.fetchHistoricalExams(baseSemesterOrder = recentSemesters.size)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val count = persistSemestersTransactional(recentSemesters + historicalSemesters)
            // Flip hasGezerId only after initial rows are committed in Room so the Exams screen
            // transitions directly to populated content with zero empty-state flash.
            credentialProvider.saveGezerId(trimmedId)
            count
        }
    }

    suspend fun syncExams(includeHistory: Boolean = true): Result<Int> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val semesters = gezerClient.fetchAllExams(includeHistory = includeHistory)
            persistSemestersTransactional(semesters)
        }
    }

    suspend fun clearGezerIdAndLocalExams() = withContext(Dispatchers.IO) {
        gezerClient.clearSession()
        credentialProvider.clearGezerId()
        pdfManager.clearAllExamPdfs()
        examDao.clearAll()
        onIdCleared()
    }

    private suspend fun persistSemestersTransactional(semesters: List<ParsedGezerSemester>): Int {
        val nowMs = System.currentTimeMillis()
        val parsedRows = semesters.flatMap { it.rows }
        val existingById = examDao.getAllOnce().associateBy { it.id }

        val entities = parsedRows.map { row ->
            val preservedPdfPath = existingById[row.id]?.localPdfPath?.takeIf { path ->
                val f = File(path)
                f.exists() && f.isFile && f.length() >= 5L
            }
            ExamRecordEntity(
                id = row.id,
                semesterOrder = row.semesterOrder,
                semesterTitle = row.semesterTitle,
                courseNumber = row.courseNumber,
                courseName = row.courseName,
                groupNumber = row.groupNumber,
                examPeriod = row.examPeriod,
                moed = row.moed,
                examDateText = row.examDateText,
                examDateEpochDay = row.examDateEpochDay,
                notebookStatus = row.notebookStatus,
                notebookStatusText = row.notebookStatusText,
                scanInputName = row.scanInputName,
                scanInputValue = row.scanInputValue,
                examGradeText = row.examGradeText,
                examGradeValue = row.examGradeValue,
                finalGradeText = row.finalGradeText,
                finalGradeValue = row.finalGradeValue,
                gradeStatus = row.gradeStatus,
                gradeStatusText = row.gradeStatusText,
                publishedAtText = row.publishedAtText,
                publishedAtEpochMs = row.publishedAtEpochMs,
                localPdfPath = preservedPdfPath,
                rowOrder = row.rowOrder,
                lastSyncedAt = nowMs,
            )
        }

        database.withTransaction {
            examDao.clearAll()
            if (entities.isNotEmpty()) {
                examDao.upsertAll(entities)
            }
        }
        return entities.size
    }
}

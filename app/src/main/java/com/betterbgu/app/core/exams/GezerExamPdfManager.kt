package com.betterbgu.app.core.exams

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.betterbgu.app.core.database.ExamDao
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.gezer.GezerClient
import com.betterbgu.app.core.network.gezer.GezerExamsParsers
import com.betterbgu.app.core.security.DirectoryCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Downloads, validates, caches, opens, and cleans up BGU Gezer scanned exam notebook PDFs
 * under `context.filesDir/exam_scans/` using privacy-safe filenames (never exposing student IDs).
 */
class GezerExamPdfManager(
    private val context: Context,
    private val gezerClient: GezerClient,
    private val examDao: ExamDao,
) {
    fun rootDir(): File = File(context.filesDir, EXAM_SCANS_SUBDIR)

    suspend fun downloadAndOpen(
        activityContext: Context,
        exam: ExamRecordEntity,
        forceRedownload: Boolean = false,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val scanInputName = exam.scanInputName?.takeIf { it.isNotBlank() }
                ?: throw IOException("No scanned exam notebook is available for this exam yet")
            val scanInputValue = exam.scanInputValue?.takeIf { it.isNotBlank() } ?: "קובץ המחברת"

            val dir = rootDir().apply { mkdirs() }
            val safeFilename = GezerExamRules.buildSafePdfFilename(exam)
            val targetFile = if (forceRedownload) {
                exam.localPdfPath?.let { path ->
                    val old = File(path)
                    if (old.exists() && old.isFile) runCatching { old.delete() }
                }
                File(dir, safeFilename)
            } else {
                exam.localPdfPath
                    ?.let { File(it) }
                    ?.takeIf { isValidCachedPdf(it) }
                    ?: File(dir, safeFilename)
            }

            if (forceRedownload || !isValidCachedPdf(targetFile)) {
                if (targetFile.exists()) targetFile.delete()
                val partFile = File(dir, "${safeFilename}.part")
                if (partFile.exists()) partFile.delete()
                try {
                    gezerClient.downloadExamPdfToFile(
                        scanInputName = scanInputName,
                        scanInputValue = scanInputValue,
                        targetPartFile = partFile,
                    )
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                } finally {
                    if (partFile.exists()) partFile.delete()
                }
            }

            if (exam.localPdfPath != targetFile.absolutePath) {
                examDao.updateLocalPdfPath(exam.id, targetFile.absolutePath)
            }

            withContext(Dispatchers.Main) {
                openLocalPdf(activityContext, targetFile)
            }
            targetFile
        }
    }

    suspend fun clearAllExamPdfs() = withContext(Dispatchers.IO) {
        DirectoryCleaner.clearDirectory(rootDir(), deleteDirectoryItself = true)
    }

    suspend fun clearAllExamPdfsAndResetDb() = withContext(Dispatchers.IO) {
        DirectoryCleaner.clearDirectory(rootDir(), deleteDirectoryItself = true)
        examDao.clearAllLocalPdfPaths()
    }

    fun measureExamScansBytes(): Long {
        val dir = rootDir()
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    private fun openLocalPdf(activityContext: Context, pdfFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile,
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_PDF)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activityContext.startActivity(viewIntent)
        } catch (_: ActivityNotFoundException) {
            val chooser = Intent.createChooser(viewIntent, "Open exam scan PDF").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                activityContext.startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                throw IllegalStateException("No PDF viewer app found on this device")
            }
        }
    }

    private fun isValidCachedPdf(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 5L) return false
        return runCatching {
            val header = ByteArray(5)
            val read = FileInputStream(file).use { it.read(header) }
            GezerExamsParsers.isValidPdfHeader(header, read)
        }.getOrDefault(false)
    }

    companion object {
        const val EXAM_SCANS_SUBDIR = "exam_scans"
        private const val MIME_PDF = "application/pdf"
    }
}

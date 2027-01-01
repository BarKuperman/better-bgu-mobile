package com.betterbgu.app.core.bgu4u

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.betterbgu.app.core.network.bgu4u.Bgu4uDistributionTerm
import com.betterbgu.app.core.network.bgu4u.Bgu4uParsers
import com.betterbgu.app.core.network.bgu4u.Bgu4uTranscriptReport
import com.betterbgu.app.core.security.DirectoryCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Caches, opens, shares, and cleans up BGU4U PDFs (registrar distributions & transcripts)
 * under `context.filesDir/bgu4u_pdfs/` using clean privacy-safe filenames.
 */
class Bgu4uPdfManager(
    private val context: Context,
) {
    fun rootDir(): File = File(context.filesDir, BGU4U_PDFS_SUBDIR)

    fun distributionPdfFile(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int = 0,
    ): File {
        val safeCourse = Bgu4uRules.toCourseNumber8(courseCode).ifBlank { "course" }
        val insSuffix = if (institution == 0) "" else "_ins$institution"
        val filename = "dist_${safeCourse}_${year}_${semester}_${term.name.lowercase()}$insSuffix.pdf"
        return File(rootDir(), filename)
    }

    suspend fun saveDistributionPdf(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        bytes: ByteArray,
        institution: Int = 0,
    ): File = withContext(Dispatchers.IO) {
        writeAtomically(distributionPdfFile(courseCode, year, semester, term, institution).name, bytes)
    }

    suspend fun saveTranscriptPdf(
        report: Bgu4uTranscriptReport,
        includeMoeds: Boolean,
        bytes: ByteArray,
    ): File = withContext(Dispatchers.IO) {
        val langTag = if (report == Bgu4uTranscriptReport.HEBREW) "he" else "en"
        val moedsTag = if (includeMoeds) "moeds" else "final"
        val filename = "transcript_${langTag}_${moedsTag}.pdf"
        writeAtomically(filename, bytes)
    }

    fun getValidCachedFile(path: String?): File? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() < 5L) return null
        return runCatching {
            val header = ByteArray(16)
            val read = file.inputStream().use { it.read(header) }
            if (read >= 5 && Bgu4uParsers.isValidPdfBytes(header.copyOf(read))) file else null
        }.getOrNull()
    }

    suspend fun openPdf(activityContext: Context, pdfFile: File) = withContext(Dispatchers.Main) {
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
            val chooser = Intent.createChooser(viewIntent, "פתח קובץ PDF").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                activityContext.startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                throw IllegalStateException("לא נמצאה אפליקציה לפתיחת קבצי PDF במכשיר")
            }
        }
    }

    suspend fun sharePdf(activityContext: Context, pdfFile: File, title: String) = withContext(Dispatchers.Main) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = MIME_PDF
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activityContext.startActivity(chooser)
    }

    suspend fun saveAndShareDistributionPng(
        activityContext: Context,
        pngBytes: ByteArray,
    ) {
        val pngFile = withContext(Dispatchers.IO) {
            writeAtomically("distribution_share.png", pngBytes)
        }
        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pngFile,
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = MIME_PNG
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, null).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(chooser)
        }
    }

    suspend fun deleteDistributionPdf(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int = 0,
    ) = withContext(Dispatchers.IO) {
        val target = distributionPdfFile(courseCode, year, semester, term, institution)
        if (target.exists()) {
            runCatching { target.delete() }
        }
    }

    suspend fun deleteDistributionPdfsForCourseTerm(
        courseCode: String,
        year: Int,
        semester: Int,
    ) = withContext(Dispatchers.IO) {
        val dir = rootDir()
        if (!dir.exists() || !dir.isDirectory) return@withContext
        val safeCourse = Bgu4uRules.toCourseNumber8(courseCode).ifBlank { return@withContext }
        val prefix = "dist_${safeCourse}_${year}_${semester}_"
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith(prefix)) {
                runCatching { file.delete() }
            }
        }
    }

    fun measureBgu4uPdfsBytes(): Long {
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

    suspend fun clearAllBgu4uPdfs() = withContext(Dispatchers.IO) {
        DirectoryCleaner.clearDirectory(rootDir(), deleteDirectoryItself = true)
    }

    private fun writeAtomically(filename: String, bytes: ByteArray): File {
        val dir = rootDir().apply { mkdirs() }
        val target = File(dir, filename)
        val part = File(dir, "$filename.part")
        if (part.exists()) part.delete()
        try {
            FileOutputStream(part).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            return target
        } finally {
            if (part.exists()) part.delete()
        }
    }

    companion object {
        const val BGU4U_PDFS_SUBDIR = "bgu4u_pdfs"
        private const val MIME_PDF = "application/pdf"
        private const val MIME_PNG = "image/png"
    }
}

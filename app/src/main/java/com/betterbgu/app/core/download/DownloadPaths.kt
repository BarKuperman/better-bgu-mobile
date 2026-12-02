package com.betterbgu.app.core.download

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Pure Kotlin filename sanitizer preserving Hebrew & English characters while removing
 * illegal Android/FAT/Windows path characters.
 */
object FilenameSanitizer {
    private val illegalCharsRegex = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val whitespaceRegex = Regex("""\s+""")
    private val reservedWindowsNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    fun sanitize(input: String, maxLength: Int = 120, fallback: String = "video"): String {
        val cleaned = input
            .replace(illegalCharsRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
            .trim('.')
            .trim()

        if (cleaned.isEmpty()) return fallback

        val truncated = if (cleaned.length > maxLength) {
            cleaned.substring(0, maxLength).trim().trim('.').trim()
        } else {
            cleaned
        }

        if (truncated.isEmpty()) return fallback

        val upperBase = truncated.substringBefore('.').uppercase()
        return if (upperBase in reservedWindowsNames) {
            "${truncated}_"
        } else {
            truncated
        }
    }
}

/**
 * Manages app-private offline storage at:
 * `<getExternalFilesDir(DIRECTORY_MOVIES)>/BetterBGU/<courseId>/`
 * with a `.nomedia` marker so Android Gallery/Photos stays clean and uninstall auto-cleans.
 */
object DownloadPaths {
    private const val ROOT_FOLDER = "BetterBGU"

    fun rootDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "Movies")
        return File(base, ROOT_FOLDER).apply {
            if (!exists()) mkdirs()
        }
    }

    fun ensureNomedia(context: Context): File {
        val root = rootDir(context)
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
        return nomedia
    }

    fun courseDir(context: Context, courseId: Long): File {
        ensureNomedia(context)
        return File(rootDir(context), courseId.toString()).apply {
            if (!exists()) mkdirs()
        }
    }

    fun partFile(context: Context, courseId: Long, lectureId: Long, streamRole: String): File {
        return File(courseDir(context, courseId), "${lectureId}_${streamRole}.mp4.part")
    }

    fun finalFile(context: Context, courseId: Long, lectureId: Long, streamRole: String): File {
        return File(courseDir(context, courseId), "${lectureId}_${streamRole}.mp4")
    }

    fun subtitleFile(context: Context, courseId: Long, lectureId: Long, langCode: String): File {
        val safeLang = FilenameSanitizer.sanitize(langCode, maxLength = 24, fallback = "sub")
        return File(courseDir(context, courseId), "${lectureId}_${safeLang}.vtt")
    }
}

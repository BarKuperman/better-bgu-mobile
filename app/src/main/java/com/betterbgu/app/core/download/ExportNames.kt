package com.betterbgu.app.core.download

import com.betterbgu.app.core.settings.ExportFolderMode
import java.io.File

internal object ExportPaths {
    const val APP_SUBFOLDER = "BetterBGU"

    fun relativePath(rootDirectory: String, mode: ExportFolderMode): String {
        val normalizedRoot = rootDirectory.trim().trimEnd('/')
        return when (mode) {
            ExportFolderMode.APP_FOLDER -> "$normalizedRoot/$APP_SUBFOLDER"
            ExportFolderMode.DIRECT -> normalizedRoot
        }
    }

    fun queryRelativePath(relativePath: String): String =
        "${relativePath.trim().trimEnd('/')}/"

    fun legacyDirectory(rootDirectory: File, mode: ExportFolderMode): File = when (mode) {
        ExportFolderMode.APP_FOLDER -> File(rootDirectory, APP_SUBFOLDER)
        ExportFolderMode.DIRECT -> rootDirectory
    }
}

internal object ExportNames {
    fun available(filename: String, taken: (String) -> Boolean): String {
        if (!taken(filename)) return filename
        val dot = filename.lastIndexOf('.').takeIf { it > 0 } ?: filename.length
        val base = filename.substring(0, dot)
        val extension = filename.substring(dot)
        var number = 1
        while (true) {
            val candidate = "$base ($number)$extension"
            if (!taken(candidate)) return candidate
            number++
        }
    }

    fun copyToDownloads(source: File, directory: File, filename: String): File {
        directory.mkdirs()
        // Reserve the name atomically, including when two exports run concurrently.
        val name = available(filename) { !File(directory, it).createNewFile() }
        val target = File(directory, name)
        try {
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            return target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }
}

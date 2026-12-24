package com.betterbgu.app.core.download

import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

internal object OfflineFilePaths {
    fun courseFile(courseDir: File, id: String, filename: String): File {
        val folder = File(courseDir, shortHash(id))
        val dot = filename.lastIndexOf('.')
        val name = if (dot in 1 until filename.lastIndex) {
            val base = FilenameSanitizer.sanitize(filename.substring(0, dot), maxLength = 70, fallback = "file")
            val ext = filename.substring(dot + 1).filter { it.isLetterOrDigit() }.take(10)
            if (ext.isNotBlank()) "$base.$ext" else base
        } else {
            FilenameSanitizer.sanitize(filename, maxLength = 80, fallback = "file")
        }
        return File(folder, name)
    }

    fun attachment(dir: File, discussionId: Long, url: String, safeName: String): File {
        // Replies in one discussion can contain different attachments with the same name.
        val key = shortHash(url.substringBefore('?').substringBefore('#'))
        return File(dir, "$discussionId/$key/$safeName")
    }

    private fun shortHash(id: String): String =
        MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /**
     * Publish complete bytes before changing Room. Until the path update commits, the old
     * name stays readable even after a process death. A retry can reuse the hard link.
     */
    suspend fun migrate(old: File, target: File, updatePath: suspend () -> Boolean): File {
        if (!old.isFile || old.length() == 0L) return target
        try {
            val dir = requireNotNull(target.parentFile)
            dir.mkdirs()
            if (!target.exists()) {
                try {
                    Files.createLink(target.toPath(), old.toPath())
                } catch (_: IOException) {
                    // Some app storage filesystems disallow hard links.
                    val temp = File(dir, ".migration.part")
                    try {
                        old.inputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                        Files.move(temp.toPath(), target.toPath())
                    } finally {
                        temp.delete()
                    }
                }
            }
            if (!target.isFile || !sameContents(old, target)) return old
            if (!updatePath()) return old
            old.delete()
            return target
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return old
        }
    }

    private fun sameContents(old: File, target: File): Boolean {
        if (Files.isSameFile(old.toPath(), target.toPath())) return true
        if (old.length() != target.length()) return false
        old.inputStream().buffered().use { left ->
            target.inputStream().buffered().use { right ->
                val a = ByteArray(DEFAULT_BUFFER_SIZE)
                val b = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = left.read(a)
                    if (count != right.read(b) || !a.contentEquals(b)) return false
                    if (count < 0) return true
                }
            }
        }
    }
}

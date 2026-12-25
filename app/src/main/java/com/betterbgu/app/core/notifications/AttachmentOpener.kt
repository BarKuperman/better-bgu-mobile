package com.betterbgu.app.core.notifications

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.betterbgu.app.core.download.FilenameSanitizer
import com.betterbgu.app.core.download.OfflineFilePaths
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.MoodleMobileClient
import com.betterbgu.app.core.network.MoodleParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Downloads Moodle announcement/forum attachments using authenticated OkHttp
 * (normalizing `/pluginfile.php/` → `/webservice/pluginfile.php/?token=...` with cookie fallback)
 * into `cacheDir/announcement_attachments/` and opens them via FileProvider ACTION_VIEW.
 */
class AttachmentOpener(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val mobileClient: MoodleMobileClient,
    private val authManager: MoodleAuthManager,
) {
    suspend fun downloadAndOpen(
        activityContext: Context,
        discussionId: Long,
        attachment: AnnouncementAttachment,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val dir = File(context.cacheDir, "announcement_attachments").apply { mkdirs() }
            val safeName = FilenameSanitizer.sanitize(attachment.filename, maxLength = 100, fallback = "attachment")
            val legacy = File(dir, "${discussionId}_$safeName")
            val target = OfflineFilePaths.attachment(dir, discussionId, attachment.fileUrl, safeName)
            target.parentFile?.mkdirs()
            val targetFile = if (target.isFile && target.length() > 0L) {
                target
            } else {
                OfflineFilePaths.migrate(legacy, target) { true }
            }
            val isHtmlAttachment = safeName.endsWith(".html", ignoreCase = true) ||
                safeName.endsWith(".htm", ignoreCase = true)

            if (targetFile.exists() && !isHtmlAttachment && looksLikeCachedHtmlError(targetFile)) {
                targetFile.delete()
            }

            if (!targetFile.exists() || targetFile.length() == 0L) {
                val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
                if (partFile.exists()) partFile.delete()
                try {
                    downloadWithAuthFallback(
                        rawUrl = attachment.fileUrl,
                        partFile = partFile,
                        isHtmlAttachment = isHtmlAttachment,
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

            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile,
                )
                val mime = attachment.mimeType.ifBlank { "*/*" }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    activityContext.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    val fallback = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "*/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        activityContext.startActivity(Intent.createChooser(fallback, "Open attachment"))
                    } catch (_: ActivityNotFoundException) {
                        throw IllegalStateException("No app found on this device to open this attachment.")
                    }
                }
            }
            targetFile
        }
    }

    private suspend fun downloadWithAuthFallback(
        rawUrl: String,
        partFile: File,
        isHtmlAttachment: Boolean,
    ) {
        val isMoodlePluginFile = mobileClient.toWebservicePluginFileUrl(rawUrl) != null
        if (isMoodlePluginFile) {
            val authedUrl = mobileClient.authenticatePluginFileUrl(rawUrl, forceRefreshToken = false)
            if (runCatching { streamValidated(authedUrl, partFile, isHtmlAttachment) }.isSuccess) {
                return
            }

            val refreshedUrl = mobileClient.authenticatePluginFileUrl(rawUrl, forceRefreshToken = true)
            if (refreshedUrl != authedUrl &&
                runCatching { streamValidated(refreshedUrl, partFile, isHtmlAttachment) }.isSuccess
            ) {
                return
            }

            val cookieUrl = mobileClient.toCookiePluginFileUrl(rawUrl)
            authManager.ensureSession().getOrThrow()
            if (runCatchingCancellable { streamValidated(cookieUrl, partFile, isHtmlAttachment) }.isSuccess) {
                return
            }
            authManager.invalidateCachedSesskey()
            authManager.ensureSession().getOrThrow()
            streamValidated(cookieUrl, partFile, isHtmlAttachment)
            return
        }

        // Non-pluginfile Moodle or external URL
        authManager.ensureSession().getOrThrow()
        if (runCatchingCancellable { streamValidated(rawUrl, partFile, isHtmlAttachment) }.isSuccess) {
            return
        }
        authManager.invalidateCachedSesskey()
        authManager.ensureSession().getOrThrow()
        streamValidated(rawUrl, partFile, isHtmlAttachment)
    }

    private fun streamValidated(
        url: String,
        partFile: File,
        isHtmlAttachment: Boolean,
    ) {
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to download attachment (HTTP ${response.code})")
            }
            val contentType = response.header("Content-Type").orEmpty()
            val finalUrl = response.request.url.toString()
            if (contentType.contains("text/html", ignoreCase = true)) {
                val snippet = response.peekBody(2048).string()
                if (!isHtmlAttachment ||
                    finalUrl.contains("login", ignoreCase = true) ||
                    MoodleParsers.isGuestOrLoginPage(finalUrl, snippet)
                ) {
                    throw IOException("Moodle returned an HTML login/error page instead of the attachment")
                }
            }
            if (contentType.contains("application/json", ignoreCase = true) &&
                !partFile.name.endsWith(".json.part", ignoreCase = true) &&
                !partFile.name.endsWith(".ipynb.part", ignoreCase = true)
            ) {
                val snippet = response.peekBody(512).string()
                if (snippet.contains("\"errorcode\"", ignoreCase = true) ||
                    snippet.contains("\"exception\"", ignoreCase = true)
                ) {
                    throw IOException("Moodle REST error while downloading attachment")
                }
            }
            val body = response.body ?: throw IOException("Empty attachment response")
            var written = 0L
            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                    }
                    output.flush()
                }
            }
            if (written == 0L) {
                throw IOException("Downloaded attachment was empty")
            }
        }
    }

    private fun looksLikeCachedHtmlError(file: File): Boolean {
        return runCatching {
            val head = file.inputStream().use { input ->
                val buf = ByteArray(128)
                val n = input.read(buf)
                if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8).trimStart()
            }
            head.startsWith("<!DOCTYPE html", ignoreCase = true) ||
                head.startsWith("<html", ignoreCase = true)
        }.getOrDefault(false)
    }
}

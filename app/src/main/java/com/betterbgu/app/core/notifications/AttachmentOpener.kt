package com.betterbgu.app.core.notifications

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.betterbgu.app.core.download.FilenameSanitizer
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.MoodleMobileClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Downloads Moodle announcement attachments using authenticated OkHttp + wstoken
 * into `cacheDir/announcement_attachments/` and opens them via FileProvider ACTION_VIEW.
 */
class AttachmentOpener(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val mobileClient: MoodleMobileClient,
) {
    suspend fun downloadAndOpen(
        activityContext: Context,
        discussionId: Long,
        attachment: AnnouncementAttachment,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "announcement_attachments").apply { mkdirs() }
            val safeName = FilenameSanitizer.sanitize(attachment.filename, maxLength = 100, fallback = "attachment")
            val targetFile = File(dir, "${discussionId}_$safeName")

            if (!targetFile.exists() || targetFile.length() == 0L) {
                val url = mobileClient.authenticatePluginFileUrl(attachment.fileUrl)
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Failed to download attachment (HTTP ${response.code})")
                    }
                    val body = response.body ?: throw IOException("Empty attachment response")
                    body.byteStream().use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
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
                    activityContext.startActivity(Intent.createChooser(fallback, "Open attachment"))
                }
            }
            targetFile
        }
    }
}

package com.betterbgu.app.ui.navigation

import com.betterbgu.app.core.network.MoodleHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class MoodlePage(val path: String, val parameter: String = "id") {
    ASSIGNMENT("/mod/assign/view.php"),
    RESOURCE("/mod/resource/view.php"),
    QUIZ("/mod/quiz/view.php"),
    COURSE("/course/view.php"),
    GRADES("/grade/report/user/index.php"),
    DISCUSSION("/mod/forum/discuss.php", "d"),
}

internal data class MoodleContentLink(val page: MoodlePage, val id: Long) {
    companion object {
        private val base = MoodleHttpClient.BASE_URL.toHttpUrl()

        fun parse(raw: String): MoodleContentLink? {
            val url = raw.toHttpUrlOrNull() ?: return null
            if (url.scheme != base.scheme || url.host != base.host || url.port != base.port ||
                url.username.isNotEmpty() || url.password.isNotEmpty()
            ) return null

            val page = MoodlePage.entries.firstOrNull {
                url.encodedPath == it.path || url.encodedPath == base.encodedPath + it.path
            } ?: return null
            // Preserve web-only actions, selected users, and anchors to specific posts or sections.
            if (url.querySize != 1 || !url.fragment.isNullOrEmpty()) return null
            val id = url.queryParameter(page.parameter)?.toLongOrNull() ?: return null
            return if (id > 0) MoodleContentLink(page, id) else null
        }
    }
}

// A forum can be synced independently of its course file index.
internal suspend inline fun <T : Any> resolveResourceLink(
    moduleId: Long,
    courseId: Long?,
    noinline find: suspend (Long) -> T?,
    sync: (Long) -> Unit,
): T? {
    find(moduleId)?.let { return it }
    if (courseId == null || courseId <= 0) return null
    sync(courseId)
    return find(moduleId)
}

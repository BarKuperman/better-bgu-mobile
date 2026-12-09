package com.betterbgu.app.core.network

import com.betterbgu.app.core.database.CoursePageModuleEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Locale

data class ParsedCoursePageSection(
    val sectionKey: String,
    val courseId: Long,
    val sectionId: Long,
    val sectionNumber: Int,
    val parentSectionKey: String?,
    val sortOrder: Int,
    val name: String,
    val summaryHtml: String,
)

data class ParsedCoursePageModule(
    val id: String,
    val courseId: Long,
    val sectionKey: String,
    val cmId: Long,
    val instanceId: Long,
    val modName: String,
    val name: String,
    val descriptionHtml: String,
    val moduleViewUrl: String,
    val destinationUrl: String?,
    val pageContentFileUrl: String?,
    val remoteModifiedAtMs: Long,
    val sortOrder: Int,
)

data class ParsedCoursePage(
    val sections: List<ParsedCoursePageSection>,
    val modules: List<ParsedCoursePageModule>,
)

data class ParsedCourseContentsBundle(
    val coursePage: ParsedCoursePage,
    val files: List<ParsedCourseFile>,
)

data class ParsedModPageContent(
    val cmId: Long,
    val name: String,
    val contentHtml: String,
    val modifiedAtMs: Long,
)

object CoursePageSyncRules {
    /**
     * Merges newly fetched course page modules with previously cached Room rows,
     * preserving offline `pageContentHtml` whenever `remoteModifiedAtMs` has not advanced.
     */
    fun mergeModules(
        remoteModules: List<ParsedCoursePageModule>,
        existingModules: List<CoursePageModuleEntity>,
        nowMs: Long,
    ): List<CoursePageModuleEntity> {
        val existingById = existingModules.associateBy { it.id }
        return remoteModules.map { remote ->
            val prev = existingById[remote.id]
            val keepCachedPage = prev != null &&
                !prev.pageContentHtml.isNullOrBlank() &&
                (remote.remoteModifiedAtMs <= 0L || prev.remoteModifiedAtMs == remote.remoteModifiedAtMs)
            CoursePageModuleEntity(
                id = remote.id,
                courseId = remote.courseId,
                sectionKey = remote.sectionKey,
                cmId = remote.cmId,
                instanceId = remote.instanceId,
                modName = remote.modName,
                name = remote.name,
                descriptionHtml = remote.descriptionHtml,
                moduleViewUrl = remote.moduleViewUrl,
                destinationUrl = remote.destinationUrl,
                pageContentFileUrl = remote.pageContentFileUrl,
                pageContentHtml = if (keepCachedPage) prev!!.pageContentHtml else null,
                remoteModifiedAtMs = remote.remoteModifiedAtMs,
                sortOrder = remote.sortOrder,
                lastSyncedAt = nowMs,
            )
        }
    }

    /**
     * Returns true for items that count as lecturer notes or readable text pages
     * (used by the "Notes & Pages" filter chip on Course Page).
     */
    fun isNoteOrPageModule(modName: String): Boolean {
        val normalized = modName.lowercase(Locale.US)
        return normalized == "label" || normalized == "page" || normalized == "book"
    }

    /**
     * Returns true when a module represents a BGU video/recording link that should jump to Videos.
     */
    fun isVideoModule(modName: String, url: String?, destinationUrl: String?): Boolean {
        val norm = modName.lowercase(Locale.US)
        if (norm == "kalvidres" || norm == "bguvideo" || norm == "mediagallery") return true
        val combined = listOfNotNull(url, destinationUrl).joinToString(" ").lowercase(Locale.US)
        return combined.contains("/mod/kalvidres/") ||
            combined.contains("video.bgu.ac.il") ||
            combined.contains("/local/bguvideo/")
    }
}

/**
 * Pure JVM parsers for the full Moodle 4.5 Course Homepage (`core_course_get_contents`,
 * `/course/view.php` Boost HTML fallback, `mod_page_get_pages_by_courses`, and `/mod/page/view.php`).
 * Zero Android dependencies.
 */
object MoodleCoursePageParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val idParamRegex = Regex("[?&]id=(\\d+)")

    fun parseCoursePageJson(
        rawJson: String,
        courseId: Long,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): ParsedCoursePage {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return ParsedCoursePage(emptyList(), emptyList())
        val rawSections = root as? JsonArray ?: return ParsedCoursePage(emptyList(), emptyList())

        // Index Moodle 4.5 delegated subsections by their `itemid` so we can place them
        // right where their placeholder `modname == "subsection"` appears inside the parent section.
        val delegatedSectionsByItemId = linkedMapOf<Long, Pair<Int, JsonObject>>()
        for ((idx, elem) in rawSections.withIndex()) {
            val secObj = elem as? JsonObject ?: continue
            val isDelegated = secObj.strField("component").equals("mod_subsection", ignoreCase = true)
            if (!isDelegated) continue
            val itemId = secObj.longField("itemid") ?: continue
            val visible = secObj.isVisibleField("uservisible") ?: secObj.isVisibleField("visible") ?: true
            if (visible) {
                delegatedSectionsByItemId[itemId] = idx to secObj
            }
        }

        val parsedSections = mutableListOf<ParsedCoursePageSection>()
        val parsedModules = mutableListOf<ParsedCoursePageModule>()
        val seenSectionKeys = mutableSetOf<String>()
        val seenModuleIds = mutableSetOf<String>()
        val consumedDelegatedItemIds = mutableSetOf<Long>()
        var globalSectionOrder = 0

        fun appendSectionModules(
            sectionKey: String,
            modules: JsonArray?,
            allowNestedSubsections: Boolean,
        ) {
            if (modules == null) return
            var moduleOrder = 0
            for (modElem in modules) {
                val modObj = modElem as? JsonObject ?: continue
                val modVisible = modObj.isVisibleField("uservisible") ?: modObj.isVisibleField("visible") ?: true
                if (!modVisible) continue
                val visibleOnCoursePage = modObj.isVisibleField("visibleoncoursepage") ?: true
                if (!visibleOnCoursePage) continue

                val modName = modObj.strField("modname").orEmpty().lowercase(Locale.US).ifBlank { "other" }
                val cmId = modObj.longField("id") ?: continue
                val instanceId = modObj.longField("instance") ?: 0L

                if (modName == "subsection") {
                    if (allowNestedSubsections && instanceId > 0L) {
                        val delegatedEntry = delegatedSectionsByItemId[instanceId]
                        if (delegatedEntry != null && consumedDelegatedItemIds.add(instanceId)) {
                            val (fallbackIdx, subObj) = delegatedEntry
                            val subSecId = subObj.longField("id") ?: instanceId
                            val subSecNum = subObj.intField("section") ?: fallbackIdx
                            val subKey = "${courseId}_$subSecId"
                            if (seenSectionKeys.add(subKey)) {
                                val subName = cleanSectionName(subObj.strField("name"), subSecNum)
                                val subSummary = cleanHtml(subObj.strField("summary").orEmpty())
                                parsedSections += ParsedCoursePageSection(
                                    sectionKey = subKey,
                                    courseId = courseId,
                                    sectionId = subSecId,
                                    sectionNumber = subSecNum,
                                    parentSectionKey = sectionKey,
                                    sortOrder = globalSectionOrder++,
                                    name = subName,
                                    summaryHtml = subSummary,
                                )
                                // Emit a lightweight anchor module so the parent section knows the exact
                                // vertical position where this delegated subsection belongs in Moodle order.
                                val anchorId = "${courseId}_sub_$subSecId"
                                if (seenModuleIds.add(anchorId)) {
                                    parsedModules += ParsedCoursePageModule(
                                        id = anchorId,
                                        courseId = courseId,
                                        sectionKey = sectionKey,
                                        cmId = cmId,
                                        instanceId = instanceId,
                                        modName = "subsection",
                                        name = subName,
                                        descriptionHtml = "",
                                        moduleViewUrl = subKey,
                                        destinationUrl = null,
                                        pageContentFileUrl = null,
                                        remoteModifiedAtMs = 0L,
                                        sortOrder = moduleOrder++,
                                    )
                                }
                                appendSectionModules(
                                    sectionKey = subKey,
                                    modules = subObj["modules"] as? JsonArray,
                                    allowNestedSubsections = false,
                                )
                            }
                        }
                    }
                    continue
                }

                val displayName = cleanPlainText(modObj.strField("name").orEmpty())
                val descriptionHtml = cleanHtml(modObj.strField("description").orEmpty())
                val modUrl = resolveUrl(baseUrl, modObj.strField("url").orEmpty())
                val contents = modObj["contents"] as? JsonArray

                var destinationUrl: String? = null
                var pageContentFileUrl: String? = null
                var remoteModifiedAtMs = 0L

                if (contents != null) {
                    val contentObjs = contents.mapNotNull { it as? JsonObject }
                    remoteModifiedAtMs = contentObjs.maxOfOrNull { c ->
                        val sec = c.longField("timemodified") ?: c.longField("timecreated") ?: 0L
                        if (sec > 0L) sec * 1000L else 0L
                    } ?: 0L

                    when (modName) {
                        "url" -> {
                            val urlObj = contentObjs.firstOrNull {
                                it.strField("type").equals("url", ignoreCase = true)
                            } ?: contentObjs.firstOrNull()
                            val rawFileUrl = urlObj?.strField("fileurl").orEmpty().trim()
                            if (rawFileUrl.isNotBlank()) {
                                destinationUrl = resolveUrl(baseUrl, rawFileUrl)
                            }
                        }
                        "page" -> {
                            val htmlObj = contentObjs.firstOrNull { c ->
                                c.strField("filename").equals("index.html", ignoreCase = true) ||
                                    c.strField("mimetype").equals("text/html", ignoreCase = true)
                            } ?: contentObjs.firstOrNull()
                            val rawFileUrl = htmlObj?.strField("fileurl").orEmpty().trim()
                            if (rawFileUrl.isNotBlank()) {
                                pageContentFileUrl = resolveUrl(baseUrl, rawFileUrl)
                            }
                        }
                    }
                }

                // Skip empty labels that carry neither name nor description
                if (modName == "label" && descriptionHtml.isBlank() && displayName.isBlank()) {
                    continue
                }

                val stableId = "${courseId}_$cmId"
                if (seenModuleIds.add(stableId)) {
                    parsedModules += ParsedCoursePageModule(
                        id = stableId,
                        courseId = courseId,
                        sectionKey = sectionKey,
                        cmId = cmId,
                        instanceId = instanceId,
                        modName = modName,
                        name = displayName.ifBlank { fallbackModuleName(modName, cmId) },
                        descriptionHtml = descriptionHtml,
                        moduleViewUrl = modUrl.ifBlank {
                            if (modName != "label") "$baseUrl/mod/$modName/view.php?id=$cmId" else ""
                        },
                        destinationUrl = destinationUrl,
                        pageContentFileUrl = pageContentFileUrl,
                        remoteModifiedAtMs = remoteModifiedAtMs,
                        sortOrder = moduleOrder++,
                    )
                }
            }
        }

        for ((fallbackIdx, sectionElem) in rawSections.withIndex()) {
            val secObj = sectionElem as? JsonObject ?: continue
            val isDelegated = secObj.strField("component").equals("mod_subsection", ignoreCase = true)
            if (isDelegated) continue // Handled inline when visiting its parent placeholder

            val visible = secObj.isVisibleField("uservisible") ?: secObj.isVisibleField("visible") ?: true
            if (!visible) continue

            val sectionNum = secObj.intField("section") ?: fallbackIdx
            val sectionId = secObj.longField("id") ?: sectionNum.toLong()
            val sectionKey = "${courseId}_$sectionId"
            if (!seenSectionKeys.add(sectionKey)) continue

            val sectionName = cleanSectionName(secObj.strField("name"), sectionNum)
            val summaryHtml = cleanHtml(secObj.strField("summary").orEmpty())
            val modules = secObj["modules"] as? JsonArray

            val beforeModCount = parsedModules.size
            val sectionSort = globalSectionOrder++
            val sectionPlaceholderIdx = parsedSections.size
            parsedSections += ParsedCoursePageSection(
                sectionKey = sectionKey,
                courseId = courseId,
                sectionId = sectionId,
                sectionNumber = sectionNum,
                parentSectionKey = null,
                sortOrder = sectionSort,
                name = sectionName,
                summaryHtml = summaryHtml,
            )

            appendSectionModules(
                sectionKey = sectionKey,
                modules = modules,
                allowNestedSubsections = true,
            )

            // Drop completely empty non-General sections (no summary and no visible modules)
            val addedModules = parsedModules.size > beforeModCount
            if (!addedModules && summaryHtml.isBlank() && sectionNum != 0) {
                parsedSections.removeAt(sectionPlaceholderIdx)
            }
        }

        return ParsedCoursePage(
            sections = parsedSections,
            modules = parsedModules,
        )
    }

    /**
     * Session-authenticated Moodle 4.5 Boost `/course/view.php` HTML fallback parser.
     */
    fun parseCoursePageHtml(
        html: String,
        courseId: Long,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): ParsedCoursePage {
        val doc = Jsoup.parse(html, baseUrl)
        val allSections = doc.select("li.section.main, div.course-section, section.course-section")
        val topLevelSections = allSections.filter { el ->
            !el.hasClass("delegated-section") &&
                el.parents().none { p -> p.hasClass("section") && p.hasClass("main") }
        }
        if (topLevelSections.isEmpty()) return ParsedCoursePage(emptyList(), emptyList())

        val parsedSections = mutableListOf<ParsedCoursePageSection>()
        val parsedModules = mutableListOf<ParsedCoursePageModule>()
        val seenSectionKeys = mutableSetOf<String>()
        val seenModuleIds = mutableSetOf<String>()
        var globalSectionOrder = 0

        fun extractHtmlModules(
            container: Element,
            sectionKey: String,
            skipDelegated: Boolean,
        ) {
            var modOrder = 0
            val activities = container.select("li.activity")
            for (act in activities) {
                if (skipDelegated && act.parents().any { it != container && it.hasClass("delegated-section") }) {
                    continue
                }
                val modName = act.classNames()
                    .firstOrNull { it.startsWith("modtype_") }
                    ?.removePrefix("modtype_")
                    ?.lowercase(Locale.US)
                    ?: continue
                val cmId = act.attr("data-id").toLongOrNull()
                    ?: act.id().removePrefix("module-").toLongOrNull()
                    ?: act.selectFirst("a[href]")?.attr("href")?.let { extractIdParam(it) }
                    ?: continue

                if (modName == "subsection") {
                    val subEl = act.selectFirst(".delegated-section") ?: continue
                    val subNum = subEl.attr("data-number").toIntOrNull()
                        ?: subEl.attr("data-sectionid").toIntOrNull()
                        ?: modOrder
                    val subSecId = subEl.attr("data-sectionid").toLongOrNull() ?: (100_000L + cmId)
                    val subKey = "${courseId}_$subSecId"
                    if (seenSectionKeys.add(subKey)) {
                        val subName = extractHtmlSectionName(subEl, subNum)
                        val subSummary = extractHtmlSectionSummary(subEl, skipDelegated = false)
                        parsedSections += ParsedCoursePageSection(
                            sectionKey = subKey,
                            courseId = courseId,
                            sectionId = subSecId,
                            sectionNumber = subNum,
                            parentSectionKey = sectionKey,
                            sortOrder = globalSectionOrder++,
                            name = subName,
                            summaryHtml = subSummary,
                        )
                        val anchorId = "${courseId}_sub_$subSecId"
                        if (seenModuleIds.add(anchorId)) {
                            parsedModules += ParsedCoursePageModule(
                                id = anchorId,
                                courseId = courseId,
                                sectionKey = sectionKey,
                                cmId = cmId,
                                instanceId = subSecId,
                                modName = "subsection",
                                name = subName,
                                descriptionHtml = "",
                                moduleViewUrl = subKey,
                                destinationUrl = null,
                                pageContentFileUrl = null,
                                remoteModifiedAtMs = 0L,
                                sortOrder = modOrder++,
                            )
                        }
                        extractHtmlModules(subEl, subKey, skipDelegated = false)
                    }
                    continue
                }

                val linkEl = act.selectFirst("a.aalink, a[href*=/mod/]")
                val rawHref = linkEl?.attr("abs:href").orEmpty().ifBlank {
                    resolveUrl(baseUrl, linkEl?.attr("href").orEmpty())
                }
                val instNameEl = act.selectFirst(".instancename")
                val displayName = instNameEl?.let { inst ->
                    inst.clone().apply { select(".accesshide").remove() }.text().trim()
                }?.takeIf { it.isNotBlank() }
                    ?: linkEl?.text()?.trim().orEmpty()

                val descHtml = if (modName == "label") {
                    cleanHtml(
                        act.selectFirst(".contentwithoutlink, .activity-altcontent, .no-overflow")?.html()
                            ?: act.html(),
                    )
                } else {
                    cleanHtml(act.selectFirst(".contentafterlink, .activity-altcontent")?.html().orEmpty())
                }

                if (modName == "label" && descHtml.isBlank() && displayName.isBlank()) continue

                val stableId = "${courseId}_$cmId"
                if (seenModuleIds.add(stableId)) {
                    parsedModules += ParsedCoursePageModule(
                        id = stableId,
                        courseId = courseId,
                        sectionKey = sectionKey,
                        cmId = cmId,
                        instanceId = 0L,
                        modName = modName,
                        name = displayName.ifBlank { fallbackModuleName(modName, cmId) },
                        descriptionHtml = descHtml,
                        moduleViewUrl = rawHref.ifBlank {
                            if (modName != "label") "$baseUrl/mod/$modName/view.php?id=$cmId" else ""
                        },
                        destinationUrl = null,
                        pageContentFileUrl = null,
                        remoteModifiedAtMs = 0L,
                        sortOrder = modOrder++,
                    )
                }
            }
        }

        topLevelSections.forEachIndexed { idx, sectionEl ->
            val sectionNum = sectionEl.attr("data-number").toIntOrNull()
                ?: sectionEl.id().removePrefix("section-").toIntOrNull()
                ?: idx
            val sectionId = sectionEl.attr("data-sectionid").toLongOrNull() ?: sectionNum.toLong()
            val sectionKey = "${courseId}_$sectionId"
            if (!seenSectionKeys.add(sectionKey)) return@forEachIndexed

            val sectionName = extractHtmlSectionName(sectionEl, sectionNum)
            val summaryHtml = extractHtmlSectionSummary(sectionEl, skipDelegated = true)
            val beforeModCount = parsedModules.size
            val insertIdx = parsedSections.size

            parsedSections += ParsedCoursePageSection(
                sectionKey = sectionKey,
                courseId = courseId,
                sectionId = sectionId,
                sectionNumber = sectionNum,
                parentSectionKey = null,
                sortOrder = globalSectionOrder++,
                name = sectionName,
                summaryHtml = summaryHtml,
            )
            extractHtmlModules(sectionEl, sectionKey, skipDelegated = true)

            if (parsedModules.size == beforeModCount && summaryHtml.isBlank() && sectionNum != 0) {
                parsedSections.removeAt(insertIdx)
            }
        }

        return ParsedCoursePage(sections = parsedSections, modules = parsedModules)
    }

    /**
     * Parses `mod_page_get_pages_by_courses` JSON into a map of `cmId -> ParsedModPageContent`.
     */
    fun parsePagesByCoursesJson(rawJson: String): Map<Long, ParsedModPageContent> {
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyMap()
        val pages = root["pages"] as? JsonArray ?: return emptyMap()
        val result = linkedMapOf<Long, ParsedModPageContent>()
        for (elem in pages) {
            val obj = elem as? JsonObject ?: continue
            val cmId = obj.longField("coursemodule") ?: continue
            val name = cleanPlainText(obj.strField("name").orEmpty())
            val contentHtml = cleanHtml(obj.strField("content").orEmpty())
            val introHtml = cleanHtml(obj.strField("intro").orEmpty())
            val combined = when {
                introHtml.isNotBlank() && contentHtml.isNotBlank() && !contentHtml.contains(introHtml) ->
                    "$introHtml<hr/>$contentHtml"
                contentHtml.isNotBlank() -> contentHtml
                else -> introHtml
            }
            val modSec = obj.longField("timemodified") ?: 0L
            result[cmId] = ParsedModPageContent(
                cmId = cmId,
                name = name,
                contentHtml = combined,
                modifiedAtMs = if (modSec > 0L) modSec * 1000L else 0L,
            )
        }
        return result
    }

    /**
     * HTML fallback parser for `/mod/page/view.php?id=<cmId>`.
     */
    fun parseModPageHtml(
        html: String,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): String {
        val doc = Jsoup.parse(html, baseUrl)
        val main = doc.selectFirst("[role=main]") ?: doc.body()
        val contentEl = main.selectFirst(".generalbox .no-overflow")
            ?: main.selectFirst(".generalbox")
            ?: main.selectFirst(".no-overflow")
            ?: main
        val clone = contentEl.clone().apply {
            select(".modified, .activity-navigation, script, style").remove()
        }
        return cleanHtml(clone.html())
    }

    private fun extractHtmlSectionName(sectionEl: Element, sectionNum: Int): String {
        val fromAttr = sectionEl.attr("data-sectionname").trim()
        if (fromAttr.isNotBlank()) return cleanPlainText(fromAttr)
        val clone = sectionEl.clone().apply { select(".delegated-section").remove() }
        val heading = clone.selectFirst("h3.sectionname, .sectionname, .section-title")?.text().orEmpty().trim()
        return heading.ifBlank { if (sectionNum == 0) "General" else "Section $sectionNum" }
    }

    private fun extractHtmlSectionSummary(sectionEl: Element, skipDelegated: Boolean): String {
        val clone = sectionEl.clone().apply {
            if (skipDelegated) select(".delegated-section").remove()
        }
        val summaryEl = clone.selectFirst(".summarytext, .summary .no-overflow, .summary") ?: return ""
        return cleanHtml(summaryEl.html())
    }

    private fun cleanSectionName(raw: String?, sectionNum: Int): String {
        val text = cleanPlainText(raw.orEmpty())
        return text.ifBlank { if (sectionNum == 0) "General" else "Section $sectionNum" }
    }

    private fun cleanPlainText(raw: String): String {
        if (raw.isBlank()) return ""
        return Jsoup.parse(raw).text().replace('\u00A0', ' ').trim()
    }

    private fun cleanHtml(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(trimmed)
        val hasContent = doc.body().text().replace('\u00A0', ' ').trim().isNotEmpty() ||
            doc.body().selectFirst("img, table, a[href]") != null
        return if (hasContent) trimmed else ""
    }

    private fun fallbackModuleName(modName: String, cmId: Long): String = when (modName) {
        "label" -> "Note"
        "page" -> "Page #$cmId"
        "resource" -> "File #$cmId"
        "folder" -> "Folder #$cmId"
        "url" -> "Link #$cmId"
        "assign" -> "Assignment #$cmId"
        "forum" -> "Forum #$cmId"
        "quiz" -> "Quiz #$cmId"
        "zoom" -> "Zoom Links #$cmId"
        else -> modName.replaceFirstChar { it.uppercaseChar() }
    }

    private fun extractIdParam(url: String): Long? = idParamRegex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()

    private fun resolveUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        return runCatching {
            URI(baseUrl.trimEnd('/') + "/").resolve(trimmed).toString()
        }.getOrElse { trimmed }
    }

    private fun JsonObject.strField(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.intField(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.longField(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.isVisibleField(key: String): Boolean? {
        val prim = this[key] as? JsonPrimitive ?: return null
        prim.booleanOrNull?.let { return it }
        prim.intOrNull?.let { return it != 0 }
        return null
    }
}

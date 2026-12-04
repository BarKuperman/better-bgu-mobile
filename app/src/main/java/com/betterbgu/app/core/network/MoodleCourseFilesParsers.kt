package com.betterbgu.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

object CourseFileItemType {
    const val FILE = "FILE"
    const val FOLDER_FILE = "FOLDER_FILE"
    const val URL = "URL"
}

object CourseFileDownloadStatus {
    const val NOT_DOWNLOADED = "NOT_DOWNLOADED"
    const val DOWNLOADING = "DOWNLOADING"
    const val DOWNLOADED = "DOWNLOADED"
    const val FAILED = "FAILED"
}

enum class CourseFileCategory {
    PDF,
    SLIDES,
    DOC,
    CODE,
    ARCHIVE,
    IMAGE,
    LINK,
    OTHER,
}

data class ParsedCourseFile(
    val id: String,
    val courseId: Long,
    val sectionIndex: Int,
    val sectionName: String,
    val moduleId: Long,
    val moduleName: String,
    val itemType: String,
    val folderName: String?,
    val folderSubpath: String?,
    val filename: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val remoteUrl: String,
    val moduleViewUrl: String,
    val remoteModifiedAtMs: Long,
)

data class ParsedHtmlFolderStub(
    val courseId: Long,
    val sectionIndex: Int,
    val sectionName: String,
    val moduleId: Long,
    val folderName: String,
    val folderUrl: String,
)

data class ParsedCourseHtmlFiles(
    val directItems: List<ParsedCourseFile>,
    val folderStubs: List<ParsedHtmlFolderStub>,
)

/**
 * Pure JVM parsers for BGU Moodle course files/folders/links via:
 * 1) Primary Mobile REST API (`core_course_get_contents`)
 * 2) Session-authenticated HTML fallback (`/course/view.php` + `/mod/folder/view.php`)
 */
object MoodleCourseFilesParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val idParamRegex = Regex("[?&]id=(\\d+)")
    private val folderContentPathRegex = Regex("""/mod_folder/content/\d+(/.*)/[^/]+$""")

    fun parseCourseContentsJson(
        rawJson: String,
        courseId: Long,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): List<ParsedCourseFile> {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val sections = root as? JsonArray ?: return emptyList()
        val results = mutableListOf<ParsedCourseFile>()
        val seenIds = mutableSetOf<String>()

        // Pass 1: Map Moodle 4.5 delegated subsections (`modname == "subsection"`) back to their parent section
        val subsectionParents = mutableMapOf<Long, Pair<Int, String>>()
        val hiddenSubsectionIds = mutableSetOf<Long>()
        for ((fallbackIdx, sectionElem) in sections.withIndex()) {
            val secObj = sectionElem as? JsonObject ?: continue
            val sectionVisible = secObj.isVisibleField("uservisible") ?: secObj.isVisibleField("visible") ?: true
            val sectionNum = secObj.intField("section") ?: fallbackIdx
            val sectionName = cleanSectionName(secObj.strField("name"), sectionNum)
            val modules = secObj["modules"] as? JsonArray ?: continue
            for (modElem in modules) {
                val modObj = modElem as? JsonObject ?: continue
                if (!modObj.strField("modname").equals("subsection", ignoreCase = true)) continue
                val instanceId = modObj.longField("instance") ?: continue
                val modVisible = modObj.isVisibleField("uservisible") ?: modObj.isVisibleField("visible") ?: true
                if (!sectionVisible || !modVisible) {
                    hiddenSubsectionIds += instanceId
                } else {
                    subsectionParents[instanceId] = sectionNum to sectionName
                }
            }
        }

        for ((fallbackIdx, sectionElem) in sections.withIndex()) {
            val secObj = sectionElem as? JsonObject ?: continue
            val sectionVisible = secObj.isVisibleField("uservisible") ?: secObj.isVisibleField("visible") ?: true
            if (!sectionVisible) continue

            val rawSectionNum = secObj.intField("section") ?: fallbackIdx
            val ownSectionName = cleanSectionName(secObj.strField("name"), rawSectionNum)
            val isDelegatedSubsection = secObj.strField("component").equals("mod_subsection", ignoreCase = true)
            val delegatedItemId = if (isDelegatedSubsection) secObj.longField("itemid") else null
            if (delegatedItemId != null && delegatedItemId in hiddenSubsectionIds) continue

            val parentInfo = delegatedItemId?.let { subsectionParents[it] }
            val sectionNum = parentInfo?.first ?: rawSectionNum
            val sectionName = if (parentInfo != null) {
                "${parentInfo.second} › $ownSectionName"
            } else {
                ownSectionName
            }

            val modules = (secObj["modules"] as? JsonArray) ?: continue
            for (modElem in modules) {
                val modObj = modElem as? JsonObject ?: continue
                val modVisible = modObj.isVisibleField("uservisible") ?: modObj.isVisibleField("visible") ?: true
                if (!modVisible) continue

                val modName = modObj.strField("modname").orEmpty().lowercase(Locale.US)
                if (modName !in SUPPORTED_MODNAMES) continue

                val cmId = modObj.longField("id") ?: continue
                val displayName = Jsoup.parse(modObj.strField("name").orEmpty()).text().trim()
                val modUrl = resolveUrl(baseUrl, modObj.strField("url").orEmpty())
                val contents = modObj["contents"] as? JsonArray

                when (modName) {
                    "resource" -> {
                        val contentObjs = contents?.mapNotNull { it as? JsonObject }.orEmpty()
                        val fileCandidates = contentObjs.filter {
                            it.strField("type").equals("file", ignoreCase = true)
                        }.ifEmpty { contentObjs }
                        val fileObj = fileCandidates.maxByOrNull { it.intField("sortorder") ?: 0 }
                        if (fileObj != null) {
                            val fileUrl = resolveUrl(baseUrl, fileObj.strField("fileurl").orEmpty())
                            if (fileUrl.isBlank()) continue
                            val filename = fileObj.strField("filename").orEmpty().trim()
                                .ifBlank { extractFilenameFromUrl(fileUrl) }
                                .ifBlank { displayName.ifBlank { "file_$cmId" } }
                            val mime = inferMimeType(filename, fileObj.strField("mimetype"))
                            val size = fileObj.longField("filesize") ?: 0L
                            val modSec = fileObj.longField("timemodified")
                                ?: fileObj.longField("timecreated")
                                ?: 0L
                            val stableId = buildStableId(courseId, cmId, "/", filename)
                            if (seenIds.add(stableId)) {
                                results += ParsedCourseFile(
                                    id = stableId,
                                    courseId = courseId,
                                    sectionIndex = sectionNum,
                                    sectionName = sectionName,
                                    moduleId = cmId,
                                    moduleName = displayName.ifBlank { filename },
                                    itemType = CourseFileItemType.FILE,
                                    folderName = null,
                                    folderSubpath = null,
                                    filename = filename,
                                    mimeType = mime,
                                    fileSizeBytes = size.coerceAtLeast(0L),
                                    remoteUrl = fileUrl,
                                    moduleViewUrl = modUrl.ifBlank { "$baseUrl/mod/resource/view.php?id=$cmId" },
                                    remoteModifiedAtMs = if (modSec > 0L) modSec * 1000L else 0L,
                                )
                            }
                        }
                    }

                    "folder" -> {
                        if (contents == null) continue
                        val folderTitle = displayName.ifBlank { "Folder #$cmId" }
                        for (entryElem in contents) {
                            val fileObj = entryElem as? JsonObject ?: continue
                            val entryType = fileObj.strField("type").orEmpty()
                            if (entryType.isNotBlank() && !entryType.equals("file", ignoreCase = true)) continue

                            val fileUrl = resolveUrl(baseUrl, fileObj.strField("fileurl").orEmpty())
                            if (fileUrl.isBlank()) continue
                            val rawSubpath = fileObj.strField("filepath").orEmpty().trim()
                            val cleanSubpath = normalizeSubpath(rawSubpath)
                            val filename = fileObj.strField("filename").orEmpty().trim()
                                .ifBlank { extractFilenameFromUrl(fileUrl) }
                                .ifBlank { "file" }
                            val mime = inferMimeType(filename, fileObj.strField("mimetype"))
                            val size = fileObj.longField("filesize") ?: 0L
                            val modSec = fileObj.longField("timemodified")
                                ?: fileObj.longField("timecreated")
                                ?: 0L
                            val stableId = buildStableId(courseId, cmId, cleanSubpath, filename)
                            if (seenIds.add(stableId)) {
                                val displayInFolder = if (cleanSubpath != "/") {
                                    "${cleanSubpath.trimStart('/')}$filename"
                                } else {
                                    filename
                                }
                                results += ParsedCourseFile(
                                    id = stableId,
                                    courseId = courseId,
                                    sectionIndex = sectionNum,
                                    sectionName = sectionName,
                                    moduleId = cmId,
                                    moduleName = displayInFolder,
                                    itemType = CourseFileItemType.FOLDER_FILE,
                                    folderName = folderTitle,
                                    folderSubpath = cleanSubpath.takeIf { it != "/" },
                                    filename = filename,
                                    mimeType = mime,
                                    fileSizeBytes = size.coerceAtLeast(0L),
                                    remoteUrl = fileUrl,
                                    moduleViewUrl = modUrl.ifBlank { "$baseUrl/mod/folder/view.php?id=$cmId" },
                                    remoteModifiedAtMs = if (modSec > 0L) modSec * 1000L else 0L,
                                )
                            }
                        }
                    }

                    "url" -> {
                        val firstContent = contents?.firstOrNull() as? JsonObject
                        val targetUrl = resolveUrl(
                            baseUrl,
                            firstContent?.strField("fileurl").orEmpty().ifBlank { modUrl },
                        )
                        if (targetUrl.isBlank()) continue
                        val linkTitle = displayName.ifBlank {
                            firstContent?.strField("filename").orEmpty().trim().ifBlank { targetUrl }
                        }
                        val hostLabel = extractFriendlyUrlLabel(targetUrl)
                        val modSec = firstContent?.longField("timemodified") ?: 0L
                        val stableId = buildStableId(courseId, cmId, "/", "url")
                        if (seenIds.add(stableId)) {
                            results += ParsedCourseFile(
                                id = stableId,
                                courseId = courseId,
                                sectionIndex = sectionNum,
                                sectionName = sectionName,
                                moduleId = cmId,
                                moduleName = linkTitle,
                                itemType = CourseFileItemType.URL,
                                folderName = null,
                                folderSubpath = null,
                                filename = hostLabel,
                                mimeType = "text/uri-list",
                                fileSizeBytes = 0L,
                                remoteUrl = targetUrl,
                                moduleViewUrl = modUrl.ifBlank { targetUrl },
                                remoteModifiedAtMs = if (modSec > 0L) modSec * 1000L else 0L,
                            )
                        }
                    }
                }
            }
        }

        return results
    }

    /**
     * Fallback HTML parser for `/course/view.php?id=<courseId>` when Mobile REST fails.
     */
    fun parseCourseFilesFromHtml(
        html: String,
        baseUrl: String,
        courseId: Long,
    ): ParsedCourseHtmlFiles {
        val doc = Jsoup.parse(html, baseUrl)
        val directItems = mutableListOf<ParsedCourseFile>()
        val folderStubs = mutableListOf<ParsedHtmlFolderStub>()
        val seenIds = mutableSetOf<String>()
        val seenFolderCmIds = mutableSetOf<Long>()

        val allSections = doc.select("li.section.main, div.course-section, section.course-section")
        val topLevelSections = allSections.filter { el ->
            !el.hasClass("delegated-section") &&
                el.parents().none { parent ->
                    parent.hasClass("section") && parent.hasClass("main")
                }
        }
        if (topLevelSections.isEmpty()) {
            extractModulesFromContainer(
                container = doc.body(),
                sectionIndex = 0,
                sectionName = "Course Files",
                baseUrl = baseUrl,
                courseId = courseId,
                directItems = directItems,
                folderStubs = folderStubs,
                seenIds = seenIds,
                seenFolderCmIds = seenFolderCmIds,
                skipDelegatedSections = false,
            )
            return ParsedCourseHtmlFiles(directItems, folderStubs)
        }

        topLevelSections.forEachIndexed { idx, sectionEl ->
            val sectionNum = sectionEl.attr("data-number").toIntOrNull()
                ?: sectionEl.attr("data-sectionid").toIntOrNull()
                ?: sectionEl.id().removePrefix("section-").toIntOrNull()
                ?: idx
            val sectionName = extractHtmlSectionName(sectionEl, sectionNum)
            extractModulesFromContainer(
                container = sectionEl,
                sectionIndex = sectionNum,
                sectionName = sectionName,
                baseUrl = baseUrl,
                courseId = courseId,
                directItems = directItems,
                folderStubs = folderStubs,
                seenIds = seenIds,
                seenFolderCmIds = seenFolderCmIds,
                skipDelegatedSections = true,
            )

            // Process Moodle 4.5 nested delegated subsections with `"Parent › Subsection"` grouping
            val delegatedSections = sectionEl.select("li.delegated-section, .delegated-section")
            for (subEl in delegatedSections) {
                val subNum = subEl.attr("data-number").toIntOrNull()
                    ?: subEl.attr("data-sectionid").toIntOrNull()
                    ?: sectionNum
                val subName = extractHtmlSectionName(subEl, subNum)
                extractModulesFromContainer(
                    container = subEl,
                    sectionIndex = sectionNum,
                    sectionName = "$sectionName › $subName",
                    baseUrl = baseUrl,
                    courseId = courseId,
                    directItems = directItems,
                    folderStubs = folderStubs,
                    seenIds = seenIds,
                    seenFolderCmIds = seenFolderCmIds,
                    skipDelegatedSections = false,
                )
            }
        }

        return ParsedCourseHtmlFiles(directItems, folderStubs)
    }

    private fun extractHtmlSectionName(sectionEl: Element, sectionNum: Int): String {
        val fromAttr = sectionEl.attr("data-sectionname").trim()
        if (fromAttr.isNotBlank()) return fromAttr
        val clone = sectionEl.clone().apply {
            select(".delegated-section").remove()
        }
        val rawHeading = clone.selectFirst("h3.sectionname, .sectionname, .section-title")?.text().orEmpty().trim()
        return rawHeading.ifBlank {
            if (sectionNum == 0) "General" else "Section $sectionNum"
        }
    }

    private fun extractModulesFromContainer(
        container: Element,
        sectionIndex: Int,
        sectionName: String,
        baseUrl: String,
        courseId: Long,
        directItems: MutableList<ParsedCourseFile>,
        folderStubs: MutableList<ParsedHtmlFolderStub>,
        seenIds: MutableSet<String>,
        seenFolderCmIds: MutableSet<Long>,
        skipDelegatedSections: Boolean,
    ) {
        val activities = container.select("li.activity.modtype_resource, li.activity.modtype_folder, li.activity.modtype_url")
        for (act in activities) {
            if (skipDelegatedSections && act.parents().any { it != container && it.hasClass("delegated-section") }) {
                continue
            }
            val anchor = act.selectFirst("a[href*=/mod/resource/view.php], a[href*=/mod/folder/view.php], a[href*=/mod/url/view.php]")
            if (anchor == null) {
                // Moodle 4.5 FOLDER_DISPLAY_INLINE renders `.foldertree` directly on course/view.php without a view.php link
                if (act.hasClass("modtype_folder")) {
                    val inlineCmId = act.attr("data-id").toLongOrNull()
                        ?: act.id().removePrefix("module-").toLongOrNull()
                        ?: continue
                    val inlineFolderName = act.selectFirst(".instancename")?.let { inst ->
                        inst.clone().apply { select(".accesshide").remove() }.text().trim()
                    }?.takeIf { it.isNotBlank() }
                        ?: act.selectFirst(".foldertree .fp-filename, .filemanager .fp-filename")?.text()?.trim()
                            ?.takeIf { it.isNotBlank() }
                        ?: "Folder #$inlineCmId"
                    val inlineStub = ParsedHtmlFolderStub(
                        courseId = courseId,
                        sectionIndex = sectionIndex,
                        sectionName = sectionName,
                        moduleId = inlineCmId,
                        folderName = inlineFolderName,
                        folderUrl = "${baseUrl.trimEnd('/')}/mod/folder/view.php?id=$inlineCmId",
                    )
                    val inlineFiles = extractFolderLinksFromElement(
                        root = act,
                        baseUrl = baseUrl,
                        stub = inlineStub,
                    )
                    for (file in inlineFiles) {
                        if (seenIds.add(file.id)) {
                            directItems += file
                        }
                    }
                }
                continue
            }
            val href = anchor.absUrl("href").ifBlank { resolveUrl(baseUrl, anchor.attr("href")) }
            val cmId = extractCmId(href) ?: continue
            val rawName = anchor.selectFirst(".instancename")?.let { inst ->
                inst.clone().apply { select(".accesshide").remove() }.text()
            } ?: anchor.text()
            val title = rawName.trim().ifBlank { "Item #$cmId" }

            when {
                act.hasClass("modtype_resource") || href.contains("/mod/resource/view.php") -> {
                    val downloadUrl = if (href.contains("redirect=")) href else "$href&redirect=1"
                    val stableId = buildStableId(courseId, cmId, "/", title)
                    if (seenIds.add(stableId)) {
                        val inferredMime = inferMimeType(title, null)
                        directItems += ParsedCourseFile(
                            id = stableId,
                            courseId = courseId,
                            sectionIndex = sectionIndex,
                            sectionName = sectionName,
                            moduleId = cmId,
                            moduleName = title,
                            itemType = CourseFileItemType.FILE,
                            folderName = null,
                            folderSubpath = null,
                            filename = title,
                            mimeType = inferredMime,
                            fileSizeBytes = 0L,
                            remoteUrl = downloadUrl,
                            moduleViewUrl = href,
                            remoteModifiedAtMs = 0L,
                        )
                    }
                }

                act.hasClass("modtype_folder") || href.contains("/mod/folder/view.php") -> {
                    if (seenFolderCmIds.add(cmId)) {
                        folderStubs += ParsedHtmlFolderStub(
                            courseId = courseId,
                            sectionIndex = sectionIndex,
                            sectionName = sectionName,
                            moduleId = cmId,
                            folderName = title,
                            folderUrl = href,
                        )
                    }
                }

                act.hasClass("modtype_url") || href.contains("/mod/url/view.php") -> {
                    val stableId = buildStableId(courseId, cmId, "/", "url")
                    if (seenIds.add(stableId)) {
                        directItems += ParsedCourseFile(
                            id = stableId,
                            courseId = courseId,
                            sectionIndex = sectionIndex,
                            sectionName = sectionName,
                            moduleId = cmId,
                            moduleName = title,
                            itemType = CourseFileItemType.URL,
                            folderName = null,
                            folderSubpath = null,
                            filename = extractFriendlyUrlLabel(href),
                            mimeType = "text/uri-list",
                            fileSizeBytes = 0L,
                            remoteUrl = href,
                            moduleViewUrl = href,
                            remoteModifiedAtMs = 0L,
                        )
                    }
                }
            }
        }
    }

    /**
     * Fallback HTML parser for `/mod/folder/view.php?id=<cmId>`.
     */
    fun parseFolderFilesFromHtml(
        html: String,
        baseUrl: String,
        stub: ParsedHtmlFolderStub,
    ): List<ParsedCourseFile> {
        val doc = Jsoup.parse(html, baseUrl)
        return extractFolderLinksFromElement(doc.body(), baseUrl, stub)
    }

    private fun extractFolderLinksFromElement(
        root: Element,
        baseUrl: String,
        stub: ParsedHtmlFolderStub,
    ): List<ParsedCourseFile> {
        val scopedLinks = root.select(".foldertree a[href*=pluginfile.php], .filemanager a[href*=pluginfile.php]")
        val links = if (scopedLinks.isNotEmpty()) scopedLinks else root.select("a[href*=pluginfile.php]")
        val results = mutableListOf<ParsedCourseFile>()
        val seen = mutableSetOf<String>()

        for (a in links) {
            val href = a.absUrl("href").ifBlank { resolveUrl(baseUrl, a.attr("href")) }
            if (href.isBlank()) continue
            val cleanHref = href.replace("forcedownload=1", "").trimEnd('?', '&')
            val filename = a.selectFirst(".fp-filename")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: a.text().trim().takeIf { it.isNotBlank() }
                ?: extractFilenameFromUrl(cleanHref)
            if (filename.isBlank()) continue

            val cleanSubpath = normalizeSubpath(extractFolderSubpathFromUrl(cleanHref))
            val stableId = buildStableId(stub.courseId, stub.moduleId, cleanSubpath, filename)
            if (seen.add(stableId)) {
                val displayInFolder = if (cleanSubpath != "/") {
                    "${cleanSubpath.trimStart('/')}$filename"
                } else {
                    filename
                }
                results += ParsedCourseFile(
                    id = stableId,
                    courseId = stub.courseId,
                    sectionIndex = stub.sectionIndex,
                    sectionName = stub.sectionName,
                    moduleId = stub.moduleId,
                    moduleName = displayInFolder,
                    itemType = CourseFileItemType.FOLDER_FILE,
                    folderName = stub.folderName,
                    folderSubpath = cleanSubpath.takeIf { it != "/" },
                    filename = filename,
                    mimeType = inferMimeType(filename, null),
                    fileSizeBytes = 0L,
                    remoteUrl = cleanHref,
                    moduleViewUrl = stub.folderUrl,
                    remoteModifiedAtMs = 0L,
                )
            }
        }

        return results
    }

    fun buildStableId(
        courseId: Long,
        moduleId: Long,
        subpath: String,
        filename: String,
    ): String {
        val normPath = normalizeSubpath(subpath)
        return "$courseId:$moduleId:$normPath:${filename.trim()}"
    }

    fun normalizeSubpath(raw: String): String {
        val trimmed = raw.trim().replace('\\', '/')
        if (trimmed.isBlank() || trimmed == "/") return "/"
        val withLeading = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return if (withLeading.endsWith("/")) withLeading else "$withLeading/"
    }

    fun inferExtension(filename: String, mimeType: String, itemType: String = CourseFileItemType.FILE): String {
        if (itemType == CourseFileItemType.URL) return "LINK"
        val dotIdx = filename.lastIndexOf('.')
        if (dotIdx in 1 until filename.length - 1) {
            val ext = filename.substring(dotIdx + 1).trim().uppercase(Locale.US)
            if (ext.length in 1..6 && ext.all { it.isLetterOrDigit() }) {
                return ext
            }
        }
        val lowerMime = mimeType.lowercase(Locale.US)
        return when {
            lowerMime.contains("pdf") -> "PDF"
            lowerMime.contains("presentation") || lowerMime.contains("powerpoint") -> "PPTX"
            lowerMime.contains("wordprocessingml") || lowerMime.contains("msword") -> "DOCX"
            lowerMime.contains("spreadsheet") || lowerMime.contains("excel") -> "XLSX"
            lowerMime.contains("zip") -> "ZIP"
            lowerMime.contains("python") -> "PY"
            lowerMime.startsWith("image/") -> lowerMime.removePrefix("image/").uppercase(Locale.US).take(4)
            lowerMime.startsWith("text/") -> "TXT"
            else -> "FILE"
        }
    }

    fun inferCategory(filename: String, mimeType: String, itemType: String): CourseFileCategory {
        if (itemType == CourseFileItemType.URL) return CourseFileCategory.LINK
        val ext = inferExtension(filename, mimeType, itemType)
        return when (ext) {
            "PDF" -> CourseFileCategory.PDF
            "PPT", "PPTX", "KEY", "ODP" -> CourseFileCategory.SLIDES
            "DOC", "DOCX", "ODT", "RTF", "XLS", "XLSX", "CSV", "TXT", "MD" -> CourseFileCategory.DOC
            "PY", "IPYNB", "JAVA", "KT", "C", "CPP", "H", "HPP", "JS", "TS", "HTML", "CSS", "JSON", "XML", "SQL", "SH", "M", "R", "TEX" -> CourseFileCategory.CODE
            "ZIP", "RAR", "7Z", "TAR", "GZ", "TGZ" -> CourseFileCategory.ARCHIVE
            "PNG", "JPG", "JPEG", "WEBP", "GIF", "SVG", "BMP" -> CourseFileCategory.IMAGE
            else -> CourseFileCategory.OTHER
        }
    }

    fun inferMimeType(filename: String, providedMime: String?): String {
        val cleaned = providedMime?.trim().orEmpty()
        if (cleaned.isNotBlank() && cleaned != "application/octet-stream" && cleaned != "document/unknown") {
            return cleaned
        }
        val dotIdx = filename.lastIndexOf('.')
        val ext = if (dotIdx in 1 until filename.length - 1) {
            filename.substring(dotIdx + 1).lowercase(Locale.US)
        } else {
            ""
        }
        return when (ext) {
            "pdf" -> "application/pdf"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "zip" -> "application/zip"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "txt", "md", "py", "java", "kt", "c", "cpp", "h", "tex", "csv" -> "text/plain"
            "json", "ipynb" -> "application/json"
            "html", "htm" -> "text/html"
            else -> cleaned.ifBlank { "application/octet-stream" }
        }
    }

    fun extractFriendlyUrlLabel(url: String): String {
        return runCatching {
            val uri = URI(url)
            val host = uri.host?.removePrefix("www.").orEmpty()
            val path = uri.path.orEmpty().trimEnd('/')
            when {
                host.isBlank() -> url
                path.isBlank() || path == "/" -> host
                else -> "$host${path.take(36)}"
            }
        }.getOrDefault(url)
    }

    private fun cleanSectionName(rawName: String?, sectionNum: Int): String {
        val cleaned = rawName?.takeIf { it.isNotBlank() }?.let { Jsoup.parse(it).text().trim() }.orEmpty()
        return cleaned.ifBlank {
            if (sectionNum == 0) "General" else "Section $sectionNum"
        }
    }

    private fun extractFolderSubpathFromUrl(url: String): String {
        val noQuery = url.substringBefore('?').substringBefore('#')
        val rawPath = folderContentPathRegex.find(noQuery)?.groupValues?.getOrNull(1) ?: return "/"
        return runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
    }

    private fun extractFilenameFromUrl(url: String): String {
        val noQuery = url.substringBefore('?').substringBefore('#')
        val raw = noQuery.substringAfterLast('/', "")
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
    }

    private fun extractCmId(url: String): Long? {
        return idParamRegex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun resolveUrl(baseUrl: String, href: String): String {
        val trimmed = href.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching {
            URI(baseUrl.trimEnd('/') + "/").resolve(trimmed).toString()
        }.getOrDefault(trimmed)
    }

    private fun JsonObject.strField(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longField(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.intField(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.isVisibleField(key: String): Boolean? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.booleanOrNull ?: prim.intOrNull?.let { it != 0 }
    }

    private val SUPPORTED_MODNAMES = setOf("resource", "folder", "url")
}

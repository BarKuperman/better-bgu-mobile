package com.betterbgu.app.core.bgu4u

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import com.betterbgu.app.core.settings.AcademicYearFormat
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * BGU academic campus for strictly isolated Historical Grade Distribution Search
 * and Registrar `SCRR016w` (`out_institution`) queries.
 *
 * Beer-Sheva (`0`) and Eilat (`4`) catalogs, recent searches, Room distribution caches,
 * and cached PDFs are kept completely separate and never merged.
 */
enum class BguCampus(
    val institutionCode: Int,
    val slug: String,
    val assetFileName: String,
    val labelHe: String,
) {
    BEER_SHEVA(
        institutionCode = 0,
        slug = "bs",
        assetFileName = "bgu_catalog_bs.json.gz",
        labelHe = "באר שבע",
    ),
    EILAT(
        institutionCode = 4,
        slug = "eilat",
        assetFileName = "bgu_catalog_eilat.json.gz",
        labelHe = "אילת",
    );

    companion object {
        fun fromInstitutionCode(code: Int?): BguCampus = when (code) {
            4 -> EILAT
            else -> BEER_SHEVA
        }

        fun fromStoredSlug(slug: String?): BguCampus? = when (slug?.trim()?.lowercase()) {
            "bs", "0", "beer_sheva", "beer-sheva" -> BEER_SHEVA
            "eilat", "4" -> EILAT
            else -> null
        }

        /**
         * Detects campus from the `Institution:` / `מוסד:` header line in BGU4U transcripts.
         * Returns `null` if the string does not clearly identify Beer-Sheva or Eilat.
         */
        fun detectFromInstitutionName(name: String?): BguCampus? {
            if (name.isNullOrBlank()) return null
            val trimmed = name.trim()
            return when {
                trimmed.contains("eilat", ignoreCase = true) || trimmed.contains("אילת") -> EILAT
                trimmed.contains("ben-gurion", ignoreCase = true) ||
                    trimmed.contains("ben gurion", ignoreCase = true) ||
                    trimmed.contains("בן-גוריון") ||
                    trimmed.contains("בן גוריון") ||
                    trimmed.contains("באר שבע") ||
                    trimmed.contains("באר-שבע") -> BEER_SHEVA
                else -> null
            }
        }
    }
}

data class BguCatalogTerm(
    val year: Int,
    val semester: Int,
) : Comparable<BguCatalogTerm> {
    val packed: Int get() = year * 10 + semester
    val displayLabelHe: String get() = Bgu4uRules.formatSemesterLabelHe(year, semester)
    fun displayLabel(yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW): String =
        Bgu4uRules.formatSemesterLabelHe(year, semester, yearFormat)

    override fun compareTo(other: BguCatalogTerm): Int {
        val y = year.compareTo(other.year)
        return if (y != 0) y else semester.compareTo(other.semester)
    }

    companion object {
        fun fromPacked(packed: Int): BguCatalogTerm? {
            val year = packed / 10
            val semester = packed % 10
            if (year !in 1995..2100 || semester !in 1..3) return null
            return BguCatalogTerm(year = year, semester = semester)
        }
    }
}

data class BguCatalogCourse(
    val courseCode: String,
    val courseNumber8: String,
    val departmentCode: String,
    val degreeLevel: Int,
    val nameHe: String,
    val aliases: List<String>,
    val terms: List<BguCatalogTerm>,
    val previousCodes: List<String> = emptyList(),
    val termCourseCodes: Map<BguCatalogTerm, String> = emptyMap(),
    internal val nameKey: String,
    internal val aliasKeys: List<String>,
    internal val previousCodeNumber8s: List<String> = emptyList(),
    internal val previousDepartmentCodes: Set<String> = emptySet(),
) {
    val latestTerm: BguCatalogTerm? get() = terms.firstOrNull()
    val earliestTerm: BguCatalogTerm? get() = terms.lastOrNull()
    val allCodes: List<String> get() = if (previousCodes.isEmpty()) listOf(courseCode) else listOf(courseCode) + previousCodes

    /**
     * Resolves the exact historical BGU course code that owned [term] (e.g. `202.1.3051` for
     * `2026-1` and `232.1.3051` for `2027-1`). For manual queries older than the earliest
     * recorded term of [courseCode], falls back to the earliest linked predecessor code.
     */
    fun courseCodeForTerm(term: BguCatalogTerm): String {
        termCourseCodes[term]?.let { return it }
        if (previousCodes.isEmpty()) return courseCode
        val ownEarliest = terms.lastOrNull { (termCourseCodes[it] ?: courseCode) == courseCode }
        return if (ownEarliest != null && term < ownEarliest) {
            previousCodes.last()
        } else {
            courseCode
        }
    }
}

data class BguCatalogDepartmentOption(
    val code: String,
    val nameHe: String,
    val courseCount: Int,
)

data class BguCampusCatalog(
    val version: Int,
    val campus: BguCampus,
    val generatedAt: String,
    val minYear: Int,
    val maxYear: Int,
    val departments: Map<String, String>,
    val courses: List<BguCatalogCourse>,
    val coursesByCode: Map<String, BguCatalogCourse>,
    val topDepartments: List<BguCatalogDepartmentOption>,
)

data class BguCatalogSearchHit(
    val course: BguCatalogCourse,
    val departmentNameHe: String?,
    val matchedAlias: String?,
    val matchedPreviousCode: String? = null,
    val activeYearRangeHe: String?,
)

@Serializable
private data class RawCatalogPayload(
    @SerialName("v") val version: Int = 1,
    @SerialName("campus") val campus: Int = -1,
    @SerialName("generatedAt") val generatedAt: String = "",
    @SerialName("minYear") val minYear: Int = 0,
    @SerialName("maxYear") val maxYear: Int = 0,
    @SerialName("depts") val depts: Map<String, String> = emptyMap(),
    @SerialName("courses") val courses: List<RawCatalogCourse> = emptyList(),
)

@Serializable
private data class RawCatalogCourse(
    @SerialName("c") val code: String,
    @SerialName("n") val name: String,
    @SerialName("a") val aliases: List<String> = emptyList(),
    @SerialName("t") val terms: List<Int> = emptyList(),
)

object BguCourseCatalogParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    const val MAX_DECOMPRESSED_BYTES: Int = 12 * 1024 * 1024

    fun parseGzip(bytes: ByteArray, expectedCampus: BguCampus): BguCampusCatalog {
        return parseStream(ByteArrayInputStream(bytes), expectedCampus)
    }

    /**
     * Streams a campus catalog directly from either a GZIP-compressed stream (`*.json.gz`, e.g.
     * CDN downloads or JVM tests) or plain UTF-8 JSON (`*.json`, as packaged by Android AAPT2
     * after decompressing `.gz` assets), avoiding large intermediate `ByteArray`/`String` copies.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun parseStream(input: InputStream, expectedCampus: BguCampus): BguCampusCatalog {
        val buffered = BufferedInputStream(input, 16 * 1024)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val isGzip = b0 == 0x1F && b1 == 0x8B
        val rawStream: InputStream = if (isGzip) GZIPInputStream(buffered, 16 * 1024) else buffered
        val bounded = BoundedInputStream(rawStream, MAX_DECOMPRESSED_BYTES)
        val raw = json.decodeFromStream(RawCatalogPayload.serializer(), bounded)
        return buildCatalog(raw, expectedCampus)
    }

    fun parseJson(jsonText: String, expectedCampus: BguCampus): BguCampusCatalog {
        val raw = json.decodeFromString(RawCatalogPayload.serializer(), jsonText)
        return buildCatalog(raw, expectedCampus)
    }

    private fun buildCatalog(raw: RawCatalogPayload, expectedCampus: BguCampus): BguCampusCatalog {
        require(raw.version >= 1) { "Unsupported catalog schema version: ${raw.version}" }
        require(raw.campus == expectedCampus.institutionCode) {
            "Catalog campus mismatch: expected ${expectedCampus.institutionCode} but got ${raw.campus}"
        }
        require(raw.courses.isNotEmpty()) { "Catalog contains no courses" }

        val courses = ArrayList<BguCatalogCourse>(raw.courses.size)

        for (item in raw.courses) {
            val code = item.code.trim()
            val name = item.name.trim()
            if (code.isEmpty() || name.isEmpty()) continue
            val parts = code.split('.')
            if (parts.size != 3) continue
            val deptCode = parts[0].padStart(3, '0')
            val degLevel = parts[1].toIntOrNull() ?: 0
            val terms = item.terms
                .mapNotNull(BguCatalogTerm::fromPacked)
                .distinct()
                .sortedDescending()
            val cleanAliases = item.aliases.map { it.trim() }.filter { it.isNotEmpty() }

            val entry = BguCatalogCourse(
                courseCode = code,
                courseNumber8 = Bgu4uRules.toCourseNumber8(code),
                departmentCode = deptCode,
                degreeLevel = degLevel,
                nameHe = name,
                aliases = cleanAliases,
                terms = terms,
                nameKey = BguCourseCatalogRules.normalizeSearchText(name),
                aliasKeys = cleanAliases.map(BguCourseCatalogRules::normalizeSearchText),
            )
            courses.add(entry)
        }

        require(courses.isNotEmpty()) { "Catalog contained no valid courses" }

        // Automatically unify split renumbered courses across verified BGU department migrations
        // (e.g. CS 202 -> 232, ISE 372 -> 237, DS 382 -> 238, Math 201 -> 214/212, etc.)
        // while preserving each historical semester's exact course code for SCRR016w queries.
        val unified = unifyMigratedLineages(courses)

        val unifiedByCode = HashMap<String, BguCatalogCourse>(unified.size + courses.size)
        val unifiedDeptCounts = HashMap<String, Int>()
        for (entry in unified) {
            unifiedByCode[entry.courseCode] = entry
            for (prevCode in entry.previousCodes) {
                unifiedByCode[prevCode] = entry
            }
            unifiedDeptCounts[entry.departmentCode] = (unifiedDeptCounts[entry.departmentCode] ?: 0) + 1
            for (prevDept in entry.previousDepartmentCodes) {
                unifiedDeptCounts[prevDept] = (unifiedDeptCounts[prevDept] ?: 0) + 1
            }
        }

        val topDepartments = unifiedDeptCounts.entries
            .mapNotNull { (code, count) ->
                val label = raw.depts[code]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                BguCatalogDepartmentOption(code = code, nameHe = label, courseCount = count)
            }
            .sortedWith(compareByDescending<BguCatalogDepartmentOption> { it.courseCount }.thenBy { it.code })

        return BguCampusCatalog(
            version = raw.version,
            campus = expectedCampus,
            generatedAt = raw.generatedAt,
            minYear = raw.minYear,
            maxYear = raw.maxYear,
            departments = raw.depts,
            courses = unified,
            coursesByCode = unifiedByCode,
            topDepartments = topDepartments,
        )
    }

    /**
     * Detects department-wide course number migrations (pairs `oldDept -> newDept` where at least
     * [MIN_MIGRATION_EXACT_MATCHES] courses share the exact `.deg.course` suffix, exact normalized
     * Hebrew name, and strict chronological handover `old.latestTerm < new.earliestTerm`), then
     * links exact-name (or alias-matching) same-degree chronological handovers across those
     * verified migrations (e.g. `202.1.3051 -> 232.1.3051` AND `202.1.2081 -> 232.1.2082`) without
     * falsely merging unrelated new courses that merely reuse an old suffix (`232.1.2081`).
     */
    private fun unifyMigratedLineages(rawCourses: List<BguCatalogCourse>): List<BguCatalogCourse> {
        val bySuffix = HashMap<String, MutableList<BguCatalogCourse>>(rawCourses.size)
        for (course in rawCourses) {
            val dotIdx = course.courseCode.indexOf('.')
            if (dotIdx <= 0) continue
            val suffix = course.courseCode.substring(dotIdx + 1)
            bySuffix.getOrPut(suffix) { ArrayList(2) }.add(course)
        }

        // Step 1: Count strict-handover exact-name + exact-suffix matches per (oldDept -> newDept)
        val migrationCounts = HashMap<Pair<String, String>, Int>()
        for (group in bySuffix.values) {
            if (group.size < 2) continue
            for (i in group.indices) {
                val a = group[i]
                val aMax = a.latestTerm ?: continue
                val aMin = a.earliestTerm ?: continue
                for (j in (i + 1) until group.size) {
                    val b = group[j]
                    if (a.departmentCode == b.departmentCode) continue
                    if (a.nameKey != b.nameKey) continue
                    val bMax = b.latestTerm ?: continue
                    val bMin = b.earliestTerm ?: continue
                    when {
                        aMax < bMin -> {
                            val key = a.departmentCode to b.departmentCode
                            migrationCounts[key] = (migrationCounts[key] ?: 0) + 1
                        }
                        bMax < aMin -> {
                            val key = b.departmentCode to a.departmentCode
                            migrationCounts[key] = (migrationCounts[key] ?: 0) + 1
                        }
                    }
                }
            }
        }

        val strongMigrations = migrationCounts.entries
            .filter { it.value >= MIN_MIGRATION_EXACT_MATCHES }
            .map { it.key }
            .toSet()
        if (strongMigrations.isEmpty()) return rawCourses

        // Step 2: Group by (degreeLevel, normalizedNameKey) so both same-suffix migrations
        // (202.1.3051 -> 232.1.3051) and renumbered migrations (202.1.2081 -> 232.1.2082) link
        // cleanly, preferring exact suffix match first when multiple same-name courses exist.
        val byDegreeAndName = HashMap<Pair<Int, String>, MutableList<BguCatalogCourse>>(rawCourses.size)
        for (course in rawCourses) {
            if (course.nameKey.isEmpty()) continue
            byDegreeAndName.getOrPut(course.degreeLevel to course.nameKey) { ArrayList(2) }.add(course)
        }

        val successorByOldCode = HashMap<String, BguCatalogCourse>()
        val claimedNewCodes = HashSet<String>()

        for (group in byDegreeAndName.values) {
            if (group.size < 2) continue
            val sorted = group.sortedWith(
                compareByDescending<BguCatalogCourse> { it.latestTerm?.packed ?: 0 }
                    .thenBy { it.courseCode },
            )
            for (older in sorted) {
                val oldMax = older.latestTerm ?: continue
                val oldSuffix = older.courseCode.substringAfter('.', "")
                val eligible = sorted.filter { newer ->
                    if (newer.courseCode == older.courseCode) return@filter false
                    if (newer.courseCode in claimedNewCodes) return@filter false
                    if ((older.departmentCode to newer.departmentCode) !in strongMigrations) return@filter false
                    val newMin = newer.earliestTerm ?: return@filter false
                    val newMax = newer.latestTerm ?: return@filter false
                    if (oldMax >= newMax) return@filter false
                    oldMax < newMin || older.terms.count { it in newer.terms } <= 1
                }
                if (eligible.isEmpty()) continue
                // Prefer exact suffix match (e.g. .1.3051), otherwise unique same-name handover (.1.2081 -> .1.2082)
                val chosen = eligible.firstOrNull { it.courseCode.substringAfter('.', "") == oldSuffix }
                    ?: if (eligible.size == 1) eligible.first() else null
                if (chosen != null) {
                    successorByOldCode[older.courseCode] = chosen
                    claimedNewCodes.add(chosen.courseCode)
                }
            }
        }

        if (successorByOldCode.isEmpty()) return rawCourses

        // Step 3: Collapse chains (e.g., A -> B -> C) into their terminal newest course
        fun resolveRoot(course: BguCatalogCourse): BguCatalogCourse {
            var curr = course
            val visited = HashSet<String>(4)
            while (visited.add(curr.courseCode)) {
                val next = successorByOldCode[curr.courseCode] ?: break
                curr = next
            }
            return curr
        }

        val membersByRootCode = LinkedHashMap<String, MutableList<BguCatalogCourse>>()
        for (course in rawCourses) {
            val root = resolveRoot(course)
            membersByRootCode.getOrPut(root.courseCode) { ArrayList(2) }.add(course)
        }

        val mergedList = ArrayList<BguCatalogCourse>(membersByRootCode.size)
        for ((rootCode, members) in membersByRootCode) {
            if (members.size == 1) {
                mergedList.add(members[0])
                continue
            }
            val ordered = members.sortedWith(
                compareByDescending<BguCatalogCourse> { it.courseCode == rootCode }
                    .thenByDescending { it.latestTerm?.packed ?: 0 }
                    .thenBy { it.courseCode },
            )
            val newest = ordered.first()
            val predecessors = ordered.drop(1)

            // Build per-term code map (newest code wins on any single overlap term)
            val termCodeMap = HashMap<BguCatalogTerm, String>()
            val allTerms = LinkedHashSet<BguCatalogTerm>()
            for (pred in predecessors.asReversed()) {
                for (t in pred.terms) {
                    allTerms.add(t)
                    termCodeMap[t] = pred.courseCode
                }
            }
            for (t in newest.terms) {
                allTerms.add(t)
                termCodeMap.remove(t) // default is newest.courseCode
            }

            // Preserve distinct historical names from predecessors as searchable aliases
            val seenAliasKeys = HashSet<String>().apply { add(newest.nameKey) }
            val mergedAliases = ArrayList<String>(newest.aliases.size + predecessors.size)
            val mergedAliasKeys = ArrayList<String>(newest.aliases.size + predecessors.size)
            fun addAliasIfNew(title: String, key: String) {
                if (title.isNotBlank() && key.isNotBlank() && seenAliasKeys.add(key)) {
                    mergedAliases.add(title)
                    mergedAliasKeys.add(key)
                }
            }
            newest.aliases.forEachIndexed { idx, a -> addAliasIfNew(a, newest.aliasKeys[idx]) }
            for (pred in predecessors) {
                addAliasIfNew(pred.nameHe, pred.nameKey)
                pred.aliases.forEachIndexed { idx, a -> addAliasIfNew(a, pred.aliasKeys[idx]) }
            }

            val prevCodes = predecessors.map { it.courseCode }
            val prevNum8s = predecessors.map { it.courseNumber8 }
            val prevDepts = predecessors.map { it.departmentCode }.filter { it != newest.departmentCode }.toSet()

            mergedList.add(
                newest.copy(
                    aliases = mergedAliases,
                    aliasKeys = mergedAliasKeys,
                    terms = allTerms.sortedDescending(),
                    previousCodes = prevCodes,
                    termCourseCodes = termCodeMap,
                    previousCodeNumber8s = prevNum8s,
                    previousDepartmentCodes = prevDepts,
                ),
            )
        }

        mergedList.sortWith(
            compareByDescending<BguCatalogCourse> { it.latestTerm?.packed ?: 0 }
                .thenBy { it.courseCode },
        )
        return mergedList
    }

    private const val MIN_MIGRATION_EXACT_MATCHES = 8

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Int,
    ) : InputStream() {
        private var totalRead = 0

        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                totalRead++
                require(totalRead <= maxBytes) { "Catalog exceeds maximum allowed size" }
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = delegate.read(b, off, len)
            if (read > 0) {
                totalRead += read
                require(totalRead <= maxBytes) { "Catalog exceeds maximum allowed size" }
            }
            return read
        }

        override fun close() = delegate.close()
    }
}

/**
 * Pure-JVM search, ranking, direct-code parsing, and term-selection rules for BGU course catalogs.
 */
object BguCourseCatalogRules {

    private val dottedCodeRegex = Regex("""^(\d{3})\.(\d)\.(\d{4})$""")
    private val separatedCodeRegex = Regex("""^(\d{3})[\s\-./](\d)[\s\-./](\d{4})$""")
    private val digits8Regex = Regex("""^(\d{3})(\d)(\d{4})$""")
    private val punctuationNormalizeRegex = Regex("""["'״׳\-–—.,:;()/\\]+""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun normalizeSearchText(text: String): String {
        return text
            .lowercase()
            .replace(punctuationNormalizeRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    /**
     * Normalizes a user-typed BGU course code into canonical 3-part dotted format (`202.1.1031`).
     * Supports `202.1.1031`, `20211031`, `202-1-1031`, and `202 1 1031`.
     */
    fun normalizeDirectCourseCode(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        dottedCodeRegex.matchEntire(trimmed)?.let { return trimmed }
        separatedCodeRegex.matchEntire(trimmed)?.let { m ->
            return "${m.groupValues[1]}.${m.groupValues[2]}.${m.groupValues[3]}"
        }
        digits8Regex.matchEntire(trimmed)?.let { m ->
            return "${m.groupValues[1]}.${m.groupValues[2]}.${m.groupValues[3]}"
        }
        return null
    }

    fun formatActiveYearRangeHe(
        terms: List<BguCatalogTerm>,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String? {
        val newest = terms.firstOrNull()?.year ?: return null
        val oldest = terms.lastOrNull()?.year ?: newest
        return Bgu4uRules.formatAcademicYearRange(oldest, newest, yearFormat)
    }

    /**
     * Computes the latest `(year, semester)` likely to already have published Registrar final
     * grade distributions based on BGU's academic calendar:
     * - Months 1..2 (Jan–Feb): Fall (sem 1) of current calendar year is wrapping up -> `year, 1`
     * - Months 3..7 (Mar–Jul): Fall (sem 1) of `year` finished -> `year, 1` (or `year, 2` in Jul)
     * - Months 8..9 (Aug–Sep): Spring (sem 2) of `year` finished -> `year, 2`
     * - Months 10..12 (Oct–Dec): Summer (sem 3) of `year` finished (Fall `year+1` still ongoing!) -> `year, 3`
     */
    fun latestLikelyPublishedTerm(calendarYear: Int, calendarMonth1To12: Int): BguCatalogTerm {
        return when (calendarMonth1To12) {
            in 1..2 -> BguCatalogTerm(year = calendarYear, semester = 1)
            in 3..6 -> BguCatalogTerm(year = calendarYear, semester = 1)
            7 -> BguCatalogTerm(year = calendarYear, semester = 2)
            in 8..9 -> BguCatalogTerm(year = calendarYear, semester = 2)
            else -> BguCatalogTerm(year = calendarYear, semester = 3)
        }
    }

    /**
     * Picks the best initial `(year, semester)` when opening a course from Historical Search:
     * prefers the newest offered term at or before [latestLikelyPublished], falling back to the
     * newest offered term overall (e.g., for brand-new courses), or [latestLikelyPublished] if no
     * offered terms are known (e.g., direct code lookup).
     */
    fun resolveDefaultHistoricalTerm(
        offeredTerms: List<BguCatalogTerm>,
        latestLikelyPublished: BguCatalogTerm,
    ): BguCatalogTerm {
        if (offeredTerms.isEmpty()) return latestLikelyPublished
        val sortedDesc = offeredTerms.sortedDescending()
        return sortedDesc.firstOrNull { it <= latestLikelyPublished } ?: sortedDesc.first()
    }

    /**
     * Steps to the next newer (`delta > 0`) or older (`delta < 0`) term.
     * When [offeredTerms] is non-empty, steps cleanly along the course's actual offered terms
     * when the current term is within their span; otherwise falls back to chronological stepping
     * between Fall (`1`) and Spring (`2`) within `1998..maxYear`.
     */
    fun stepTerm(
        current: BguCatalogTerm,
        delta: Int,
        offeredTerms: List<BguCatalogTerm>,
        minYear: Int = 1998,
        maxYear: Int = 2027,
    ): BguCatalogTerm? {
        if (delta == 0) return current
        val sortedDesc = offeredTerms.distinct().sortedDescending()
        if (sortedDesc.isNotEmpty()) {
            val exactIdx = sortedDesc.indexOf(current)
            if (exactIdx >= 0) {
                val targetIdx = exactIdx - delta // delta > 0 -> newer (smaller index)
                if (targetIdx in sortedDesc.indices) return sortedDesc[targetIdx]
            } else {
                val neighbor = if (delta < 0) {
                    sortedDesc.firstOrNull { it < current }
                } else {
                    sortedDesc.lastOrNull { it > current }
                }
                if (neighbor != null) return neighbor
            }
        }
        // Chronological fallback (sem 1 <-> sem 2, or from sem 3 -> sem 2 / next year sem 1)
        val candidate = if (delta < 0) {
            when (current.semester) {
                3 -> BguCatalogTerm(current.year, 2)
                2 -> BguCatalogTerm(current.year, 1)
                else -> BguCatalogTerm(current.year - 1, 2)
            }
        } else {
            when (current.semester) {
                1 -> BguCatalogTerm(current.year, 2)
                2 -> BguCatalogTerm(current.year + 1, 1)
                else -> BguCatalogTerm(current.year + 1, 1)
            }
        }
        return candidate.takeIf { it.year in minYear..maxYear }
    }

    /**
     * Searches a single campus catalog by course name, historical alias, 3-part code, 8-digit code,
     * or department name, with optional department filter. Results prioritize exact/prefix code hits,
     * exact/prefix title hits, active recent courses over older retired courses, and alias hits.
     */
    fun search(
        catalog: BguCampusCatalog,
        query: String,
        departmentCode: String? = null,
        limit: Int = 60,
    ): List<BguCatalogSearchHit> {
        val rawQuery = query.trim()
        val deptFilter = departmentCode?.trim()?.takeIf { it.isNotEmpty() }

        if (rawQuery.isEmpty()) {
            val seq = catalog.courses.asSequence()
                .let { s ->
                    if (deptFilter != null) {
                        s.filter { it.departmentCode == deptFilter || deptFilter in it.previousDepartmentCodes }
                    } else {
                        s
                    }
                }
                .take(limit)
            return seq.map { course ->
                BguCatalogSearchHit(
                    course = course,
                    departmentNameHe = catalog.departments[course.departmentCode],
                    matchedAlias = null,
                    matchedPreviousCode = course.previousCodes.firstOrNull(),
                    activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                )
            }.toList()
        }

        val normalizedQuery = normalizeSearchText(rawQuery)
        val tokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }
        val digitsOnly = rawQuery.filter { it.isDigit() }
        val directCode = normalizeDirectCourseCode(rawQuery)

        data class ScoredHit(
            val score: Int,
            val latestPacked: Int,
            val hit: BguCatalogSearchHit,
        )

        val scored = ArrayList<ScoredHit>(minOf(limit * 2, 128))

        for (course in catalog.courses) {
            if (deptFilter != null &&
                course.departmentCode != deptFilter &&
                deptFilter !in course.previousDepartmentCodes
            ) {
                continue
            }

            val deptName = catalog.departments[course.departmentCode]
            val latestPacked = course.latestTerm?.packed ?: 0
            val defaultPrevCode = course.previousCodes.firstOrNull()

            // 1. Exact or prefix code match (current code OR linked predecessor code)
            if (directCode != null && (course.courseCode == directCode || directCode in course.previousCodes)) {
                scored.add(
                    ScoredHit(
                        score = if (course.courseCode == directCode) 10_000 else 9_800,
                        latestPacked = latestPacked,
                        hit = BguCatalogSearchHit(
                            course = course,
                            departmentNameHe = deptName,
                            matchedAlias = null,
                            matchedPreviousCode = if (directCode in course.previousCodes) directCode else defaultPrevCode,
                            activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                        ),
                    ),
                )
                continue
            }

            val prefixMatchedPrev = course.previousCodes.firstOrNull { it.startsWith(rawQuery) }
                ?: if (digitsOnly.length >= 3) {
                    val idx = course.previousCodeNumber8s.indexOfFirst { it.startsWith(digitsOnly) }
                    if (idx >= 0) course.previousCodes.getOrNull(idx) else null
                } else {
                    null
                }
            if (course.courseCode.startsWith(rawQuery) ||
                (digitsOnly.length >= 3 && course.courseNumber8.startsWith(digitsOnly)) ||
                prefixMatchedPrev != null
            ) {
                scored.add(
                    ScoredHit(
                        score = if (prefixMatchedPrev == null) 8_500 else 8_200,
                        latestPacked = latestPacked,
                        hit = BguCatalogSearchHit(
                            course = course,
                            departmentNameHe = deptName,
                            matchedAlias = null,
                            matchedPreviousCode = prefixMatchedPrev ?: defaultPrevCode,
                            activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                        ),
                    ),
                )
                continue
            }

            val containsMatchedPrev = course.previousCodes.firstOrNull { it.contains(rawQuery) }
                ?: if (digitsOnly.length >= 4) {
                    val idx = course.previousCodeNumber8s.indexOfFirst { it.contains(digitsOnly) }
                    if (idx >= 0) course.previousCodes.getOrNull(idx) else null
                } else {
                    null
                }
            if (course.courseCode.contains(rawQuery) ||
                (digitsOnly.length >= 4 && course.courseNumber8.contains(digitsOnly)) ||
                containsMatchedPrev != null
            ) {
                scored.add(
                    ScoredHit(
                        score = 6_500,
                        latestPacked = latestPacked,
                        hit = BguCatalogSearchHit(
                            course = course,
                            departmentNameHe = deptName,
                            matchedAlias = null,
                            matchedPreviousCode = containsMatchedPrev ?: defaultPrevCode,
                            activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                        ),
                    ),
                )
                continue
            }

            if (tokens.isEmpty()) continue

            // 2. Latest Hebrew title match
            if (tokens.all { course.nameKey.contains(it) }) {
                val baseScore = when {
                    course.nameKey == normalizedQuery -> 9_000
                    course.nameKey.startsWith(normalizedQuery) -> 7_500
                    else -> 5_500
                }
                scored.add(
                    ScoredHit(
                        score = baseScore,
                        latestPacked = latestPacked,
                        hit = BguCatalogSearchHit(
                            course = course,
                            departmentNameHe = deptName,
                            matchedAlias = null,
                            matchedPreviousCode = defaultPrevCode,
                            activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                        ),
                    ),
                )
                continue
            }

            // 3. Historical alias match (includes renamed predecessor titles)
            var matchedAliasIdx = -1
            for (idx in course.aliasKeys.indices) {
                if (tokens.all { course.aliasKeys[idx].contains(it) }) {
                    matchedAliasIdx = idx
                    break
                }
            }
            if (matchedAliasIdx >= 0) {
                val aliasKey = course.aliasKeys[matchedAliasIdx]
                val baseScore = if (aliasKey.startsWith(normalizedQuery)) 4_800 else 4_200
                scored.add(
                    ScoredHit(
                        score = baseScore,
                        latestPacked = latestPacked,
                        hit = BguCatalogSearchHit(
                            course = course,
                            departmentNameHe = deptName,
                            matchedAlias = course.aliases[matchedAliasIdx],
                            matchedPreviousCode = defaultPrevCode,
                            activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                        ),
                    ),
                )
                continue
            }

            // 4. Combined title + department name match (e.g. searching department name + keyword)
            if (!deptName.isNullOrBlank()) {
                val deptKey = normalizeSearchText(deptName)
                if (tokens.all { course.nameKey.contains(it) || deptKey.contains(it) }) {
                    scored.add(
                        ScoredHit(
                            score = 2_500,
                            latestPacked = latestPacked,
                            hit = BguCatalogSearchHit(
                                course = course,
                                departmentNameHe = deptName,
                                matchedAlias = null,
                                matchedPreviousCode = defaultPrevCode,
                                activeYearRangeHe = formatActiveYearRangeHe(course.terms),
                            ),
                        ),
                    )
                }
            }
        }

        scored.sortWith(
            compareByDescending<ScoredHit> { it.score }
                .thenByDescending { it.latestPacked }
                .thenBy { it.hit.course.courseCode },
        )

        return scored.take(limit).map { it.hit }
    }

    data class MultiYearTermsSelection(
        val terms: List<BguCatalogTerm>,
        val totalMatchingCount: Int,
    )

    /**
     * Returns the sorted distinct academic seasons (`1`=א', `2`=ב', `3`=קיץ) in which this course
     * has published offerings (or `[1, 2, 3]` for unlisted direct-code courses without catalog history).
     */
    fun availableComparisonSeasons(
        offeredTerms: List<BguCatalogTerm>,
        latestLikelyPublished: BguCatalogTerm,
        activeTerm: BguCatalogTerm,
    ): List<Int> {
        if (offeredTerms.isEmpty()) return listOf(1, 2, 3)
        val pool = publishedTermPool(offeredTerms, activeTerm, latestLikelyPublished)
        return pool.map { it.semester }
            .filter { it in 1..3 }
            .distinct()
            .sorted()
    }

    /**
     * Resolves the smart default season filter for Multi-Year Comparison:
     * - Single-season course (e.g. `א'` only) -> `null` (no redundant filter pills).
     * - Multi-season course -> defaults to [activeTerm]'s semester (`same semester`) when at least
     *   2 offerings exist in that season (or catalog history is empty), otherwise falls back to
     *   `null` (`all semesters`) so a one-off summer run doesn't show a 1-row comparison.
     */
    fun resolveDefaultComparisonSeason(
        offeredTerms: List<BguCatalogTerm>,
        activeTerm: BguCatalogTerm,
        latestLikelyPublished: BguCatalogTerm,
    ): Int? {
        if (offeredTerms.isEmpty()) return activeTerm.semester.takeIf { it in 1..3 }
        val pool = publishedTermPool(offeredTerms, activeTerm, latestLikelyPublished)
        val seasons = pool.map { it.semester }.filter { it in 1..3 }.distinct()
        if (seasons.size <= 1) return null
        val sameSeasonCount = pool.count { it.semester == activeTerm.semester }
        return if (sameSeasonCount >= 2) activeTerm.semester else null
    }

    /**
     * Builds the paginated multi-year comparison target list filtered by optional [seasonFilter]
     * (`1`=א', `2`=ב', `3`=קיץ, `null`=all semesters), returning both the current batch (up to
     * [maxTerms]) and total matching term count for `+ Load more` controls.
     */
    fun selectMultiYearComparisonTermsWithTotal(
        offeredTerms: List<BguCatalogTerm>,
        activeTerm: BguCatalogTerm,
        latestLikelyPublished: BguCatalogTerm,
        seasonFilter: Int? = null,
        maxTerms: Int = 5,
    ): MultiYearTermsSelection {
        if (offeredTerms.isNotEmpty()) {
            val pool = publishedTermPool(offeredTerms, activeTerm, latestLikelyPublished)
            val filtered = if (seasonFilter != null) {
                pool.filter { it.semester == seasonFilter }
            } else {
                pool
            }
            return MultiYearTermsSelection(
                terms = filtered.take(maxTerms),
                totalMatchingCount = filtered.size,
            )
        }

        // Fallback for direct-code courses without catalog term history
        val synthesized = ArrayList<BguCatalogTerm>(10)
        if (seasonFilter != null) {
            val startYear = maxOf(activeTerm.year, latestLikelyPublished.year)
            for (y in startYear downTo maxOf(1998, startYear - 9)) {
                val candidate = BguCatalogTerm(year = y, semester = seasonFilter)
                if (candidate <= latestLikelyPublished || candidate == activeTerm) {
                    synthesized.add(candidate)
                }
            }
        } else {
            var cursor: BguCatalogTerm? = activeTerm
            while (cursor != null && synthesized.size < 10) {
                synthesized.add(cursor)
                cursor = stepTerm(cursor, delta = -1, offeredTerms = emptyList())
            }
        }
        return MultiYearTermsSelection(
            terms = synthesized.take(maxTerms),
            totalMatchingCount = synthesized.size,
        )
    }

    /**
     * Builds the compact multi-year comparison target list (up to [maxTerms] most recent terms
     * likely to have published distributions) for polite sequential lookup.
     */
    fun selectMultiYearComparisonTerms(
        offeredTerms: List<BguCatalogTerm>,
        activeTerm: BguCatalogTerm,
        latestLikelyPublished: BguCatalogTerm,
        maxTerms: Int = 5,
        seasonFilter: Int? = null,
    ): List<BguCatalogTerm> = selectMultiYearComparisonTermsWithTotal(
        offeredTerms = offeredTerms,
        activeTerm = activeTerm,
        latestLikelyPublished = latestLikelyPublished,
        seasonFilter = seasonFilter,
        maxTerms = maxTerms,
    ).terms

    private fun publishedTermPool(
        offeredTerms: List<BguCatalogTerm>,
        activeTerm: BguCatalogTerm,
        latestLikelyPublished: BguCatalogTerm,
    ): List<BguCatalogTerm> {
        val sorted = offeredTerms.distinct().sortedDescending()
        val published = sorted.filter { it <= latestLikelyPublished || it == activeTerm }
        return if (published.isNotEmpty()) published else sorted
    }
}

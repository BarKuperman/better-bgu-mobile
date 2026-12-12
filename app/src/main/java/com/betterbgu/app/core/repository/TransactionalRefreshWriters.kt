package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.database.CourseGradeSummaryEntity
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.database.CoursePageSectionEntity
import com.betterbgu.app.core.network.CoursePageSyncRules
import com.betterbgu.app.core.network.ParsedCourseFile
import com.betterbgu.app.core.network.ParsedCoursePage
import com.betterbgu.app.core.network.ParsedGradeItem

/**
 * Transactional storage port for atomically refreshing Course Page sections/modules,
 * Course Files, and section sync timestamps without intermediate empty Room emissions.
 */
internal interface CoursePageRefreshStore {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun getPageModulesByCourseOnce(courseId: Long): List<CoursePageModuleEntity>
    suspend fun deleteSectionsForCourse(courseId: Long)
    suspend fun deleteModulesForCourse(courseId: Long)
    suspend fun upsertSections(sections: List<CoursePageSectionEntity>)
    suspend fun upsertModules(modules: List<CoursePageModuleEntity>)
    suspend fun getFilesByCourseOnce(courseId: Long): List<CourseFileEntity>
    suspend fun upsertFiles(files: List<CourseFileEntity>)
    suspend fun deleteFilesByIds(courseId: Long, ids: List<String>)
    suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long)
}

/**
 * Transactional storage port for atomically refreshing Course Grade items, the course total
 * summary (removing stale summaries when no course total exists), and the grades sync marker.
 */
internal interface CourseGradesRefreshStore {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun getGradeItemsByCourseOnce(courseId: Long): List<CourseGradeItemEntity>
    suspend fun getSectionLastSyncedAt(courseId: Long, sectionKey: String): Long
    suspend fun deleteItemsForCourse(courseId: Long)
    suspend fun upsertItems(items: List<CourseGradeItemEntity>)
    suspend fun upsertSummary(summary: CourseGradeSummaryEntity)
    suspend fun deleteSummaryForCourse(courseId: Long)
    suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long)
}

internal object CoursePageRefreshWriter {
    suspend fun replaceAtomically(
        store: CoursePageRefreshStore,
        courseId: Long,
        courseName: String,
        coursePage: ParsedCoursePage,
        files: List<ParsedCourseFile>,
        usedHtmlFallback: Boolean,
        nowMs: Long,
        localFileExists: (String) -> Boolean,
    ): CoursePageAndFilesRefreshSummary {
        val sectionEntities = coursePage.sections.map { sec ->
            CoursePageSectionEntity(
                sectionKey = sec.sectionKey,
                courseId = sec.courseId,
                sectionId = sec.sectionId,
                sectionNumber = sec.sectionNumber,
                parentSectionKey = sec.parentSectionKey,
                sortOrder = sec.sortOrder,
                name = sec.name,
                summaryHtml = sec.summaryHtml,
                lastSyncedAt = nowMs,
            )
        }
        validateSections(courseId, sectionEntities)

        return store.runInTransaction {
            val existingPageModules = store.getPageModulesByCourseOnce(courseId)
            val mergedModules = CoursePageSyncRules.mergeModules(
                remoteModules = coursePage.modules,
                existingModules = existingPageModules,
                nowMs = nowMs,
            )
            validateModules(courseId, mergedModules)

            val existingFiles = store.getFilesByCourseOnce(courseId)
            val fileMerge = CourseFileSyncRules.mergeRemoteWithLocal(
                courseName = courseName,
                remoteFiles = files,
                existingLocal = existingFiles,
                nowMs = nowMs,
                localFileExists = localFileExists,
            )

            store.deleteSectionsForCourse(courseId)
            store.deleteModulesForCourse(courseId)
            if (sectionEntities.isNotEmpty()) {
                store.upsertSections(sectionEntities)
            }
            if (mergedModules.isNotEmpty()) {
                store.upsertModules(mergedModules)
            }
            if (fileMerge.mergedEntities.isNotEmpty()) {
                store.upsertFiles(fileMerge.mergedEntities)
            }
            if (fileMerge.staleRemoteIdsToDelete.isNotEmpty()) {
                store.deleteFilesByIds(courseId, fileMerge.staleRemoteIdsToDelete)
            }

            store.recordSectionSynced(courseId, "course_page", nowMs)
            store.recordSectionSynced(courseId, "files", nowMs)

            CoursePageAndFilesRefreshSummary(
                sectionCount = sectionEntities.count { it.parentSectionKey == null },
                moduleCount = mergedModules.count { it.modName != "subsection" },
                filesCount = fileMerge.mergedEntities.size,
                updatedOfflineFilesCount = fileMerge.updatedOfflineCount,
                usedHtmlFallback = usedHtmlFallback,
            )
        }
    }

    internal fun validateSections(courseId: Long, sections: List<CoursePageSectionEntity>) {
        val seenKeys = HashSet<String>(sections.size)
        for (sec in sections) {
            require(sec.courseId == courseId) {
                "Course page section ${sec.sectionKey} belongs to course ${sec.courseId}, expected $courseId"
            }
            require(sec.sectionKey.isNotBlank()) { "Course page section key must not be blank" }
            require(seenKeys.add(sec.sectionKey)) {
                "Duplicate course page section key: ${sec.sectionKey}"
            }
        }
    }

    internal fun validateModules(courseId: Long, modules: List<CoursePageModuleEntity>) {
        val seenIds = HashSet<String>(modules.size)
        for (mod in modules) {
            require(mod.courseId == courseId) {
                "Course page module ${mod.id} belongs to course ${mod.courseId}, expected $courseId"
            }
            require(mod.id.isNotBlank() && mod.sectionKey.isNotBlank()) {
                "Course page module id and sectionKey must not be blank"
            }
            require(seenIds.add(mod.id)) {
                "Duplicate course page module id: ${mod.id}"
            }
        }
    }
}

internal object CourseGradesRefreshWriter {
    suspend fun replaceAtomically(
        store: CourseGradesRefreshStore,
        courseId: Long,
        courseName: String,
        fetchedItems: List<ParsedGradeItem>,
        usedHtmlFallback: Boolean,
        nowMs: Long,
    ): CourseGradesRefreshSummary {
        val entities = fetchedItems.map { item ->
            CourseGradeItemEntity(
                id = item.id,
                gradeItemId = item.gradeItemId,
                courseId = item.courseId,
                courseName = item.courseName.ifBlank { courseName },
                itemName = item.itemName,
                itemType = item.itemType,
                itemModule = item.itemModule,
                cmId = item.cmId,
                categoryId = item.categoryId,
                categoryName = item.categoryName,
                sortOrder = item.sortOrder,
                gradeRaw = item.gradeRaw,
                gradeFormatted = item.gradeFormatted,
                gradeMin = item.gradeMin,
                gradeMax = item.gradeMax,
                rangeFormatted = item.rangeFormatted,
                percentageFormatted = item.percentageFormatted,
                letterGradeFormatted = item.letterGradeFormatted,
                weightFormatted = item.weightFormatted,
                averageFormatted = item.averageFormatted,
                feedbackHtml = item.feedbackHtml,
                isHidden = item.isHidden,
                isLocked = item.isLocked,
                lastSyncedAt = nowMs,
            )
        }
        validateGradeItems(courseId, entities)

        return store.runInTransaction {
            val existingItems = store.getGradeItemsByCourseOnce(courseId)
            val hasSyncedBefore = store.getSectionLastSyncedAt(courseId, "grades") > 0L
            val notificationEvents = GradeDiffRules.diffCourseGrades(
                existing = existingItems,
                fetched = entities,
                hasSyncedGradesBefore = hasSyncedBefore,
                fallbackCourseName = courseName,
            )

            store.deleteItemsForCourse(courseId)
            if (entities.isNotEmpty()) {
                store.upsertItems(entities)
            }

            val courseTotalRow = entities.firstOrNull { it.itemType == "course" }
            if (courseTotalRow != null) {
                store.upsertSummary(
                    CourseGradeSummaryEntity(
                        courseId = courseId,
                        courseName = courseName.ifBlank { courseTotalRow.courseName },
                        gradeFormatted = courseTotalRow.gradeFormatted.ifBlank { "-" },
                        rawGrade = courseTotalRow.gradeRaw?.toString().orEmpty(),
                        rank = null,
                        lastSyncedAt = nowMs,
                    ),
                )
            } else {
                // Ensure a removed course total cannot survive as a stale summary.
                store.deleteSummaryForCourse(courseId)
            }

            store.recordSectionSynced(courseId, "grades", nowMs)

            CourseGradesRefreshSummary(
                itemCount = entities.count { it.itemType != "course" && it.itemType != "category" },
                courseTotalFormatted = courseTotalRow?.gradeFormatted.orEmpty(),
                usedHtmlFallback = usedHtmlFallback,
                notificationEvents = notificationEvents,
            )
        }
    }

    internal fun validateGradeItems(courseId: Long, items: List<CourseGradeItemEntity>) {
        val seenIds = HashSet<String>(items.size)
        for (item in items) {
            require(item.courseId == courseId) {
                "Grade item ${item.id} belongs to course ${item.courseId}, expected $courseId"
            }
            require(item.id.isNotBlank()) { "Grade item id must not be blank" }
            require(seenIds.add(item.id)) { "Duplicate grade item id: ${item.id}" }
        }
    }
}

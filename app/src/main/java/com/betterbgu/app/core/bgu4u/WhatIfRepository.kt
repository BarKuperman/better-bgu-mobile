package com.betterbgu.app.core.bgu4u

import androidx.room.withTransaction
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.WhatIfCourseOverrideEntity
import com.betterbgu.app.core.database.WhatIfCustomCourseEntity
import kotlinx.coroutines.flow.Flow

data class WhatIfResetSnapshot(
    val overrides: List<WhatIfCourseOverrideEntity>,
    val customCourses: List<WhatIfCustomCourseEntity>,
)

/**
 * Local Room persistence for What-If Grade Calculator simulations:
 * per-course overrides on official BGU4U courses and user-added catalog/free courses.
 */
class WhatIfRepository(
    private val database: AppDatabase,
) {
    private val dao = database.whatIfDao()

    fun observeAllOverrides(): Flow<List<WhatIfCourseOverrideEntity>> = dao.observeAllOverrides()

    fun observeAllCustomCourses(): Flow<List<WhatIfCustomCourseEntity>> = dao.observeAllCustomCourses()

    suspend fun saveOverride(override: WhatIfCourseOverrideEntity) {
        dao.upsertOverride(override)
    }

    suspend fun deleteOverride(bgu4uRecordId: String) {
        dao.deleteOverride(bgu4uRecordId)
    }

    suspend fun saveCustomCourse(course: WhatIfCustomCourseEntity) {
        dao.upsertCustomCourse(course)
    }

    suspend fun deleteCustomCourse(id: String) {
        dao.deleteCustomCourse(id)
    }

    suspend fun resetAllReturningSnapshot(): WhatIfResetSnapshot {
        val snapshot = database.withTransaction {
            val overrides = dao.getAllOverridesOnce()
            val customs = dao.getAllCustomCoursesOnce()
            dao.clearOverrides()
            dao.clearCustomCourses()
            WhatIfResetSnapshot(overrides = overrides, customCourses = customs)
        }
        return snapshot
    }

    suspend fun restoreSnapshot(snapshot: WhatIfResetSnapshot) {
        database.withTransaction {
            if (snapshot.overrides.isNotEmpty()) {
                dao.upsertAllOverrides(snapshot.overrides)
            }
            if (snapshot.customCourses.isNotEmpty()) {
                dao.upsertAllCustomCourses(snapshot.customCourses)
            }
        }
    }
}

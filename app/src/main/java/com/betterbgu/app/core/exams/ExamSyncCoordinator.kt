package com.betterbgu.app.core.exams

import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.Bgu4uSyncResult
import com.betterbgu.app.core.mobitti.MobittiRepository
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ExamSyncOutcome(
    val hasGezerId: Boolean,
    val gezerResult: Result<Int>? = null,
    val mobittiResult: Result<Int>? = null,
    val bgu4uResult: Result<Bgu4uSyncResult>? = null,
    val syncedAtMs: Long = 0L,
) {
    val anyPrimarySucceeded: Boolean
        get() = if (hasGezerId) {
            gezerResult?.isSuccess == true || mobittiResult?.isSuccess == true
        } else {
            mobittiResult?.isSuccess == true
        }
}

/**
 * Shared single-flight staleness coordinator for BGU Gezer, Mobitti, and BGU4U exam/grade syncs.
 *
 * Ensures [com.betterbgu.app.feature.exams.ExamsViewModel],
 * [com.betterbgu.app.feature.coursehub.CourseHubViewModel], and
 * [com.betterbgu.app.feature.grades.CourseGradesViewModel] share one 5-minute Gezer/Mobitti TTL
 * and 15-minute BGU4U TTL without duplicate concurrent logins or per-course network storms.
 */
class ExamSyncCoordinator(
    private val scope: CoroutineScope,
    private val credentialProvider: CredentialProvider,
    private val gezerRepository: GezerRepository,
    private val mobittiRepository: MobittiRepository,
    private val bgu4uRepository: Bgu4uRepository,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var inFlightFullSync: Deferred<ExamSyncOutcome>? = null
    private var inFlightBgu4uSync: Deferred<Result<Bgu4uSyncResult>>? = null

    private val _lastSessionSyncedAtMs = MutableStateFlow(0L)
    val lastSessionSyncedAtMs: StateFlow<Long> = _lastSessionSyncedAtMs.asStateFlow()

    private val _lastBgu4uSessionSyncedAtMs = MutableStateFlow(0L)
    val lastBgu4uSessionSyncedAtMs: StateFlow<Long> = _lastBgu4uSessionSyncedAtMs.asStateFlow()

    /**
     * Triggers the same staleness-based refresh used on the Gezer Exams screen:
     * - Full sync (Gezer + Mobitti + soft BGU4U, or Mobitti-only if Gezer ID isn't set) when
     *   stale beyond [GEZER_MOBITTI_STALE_MS] (5 min).
     * - Soft BGU4U-only sync when Gezer/Mobitti are fresh but BGU4U is stale beyond
     *   [BGU4U_STALE_MS] (15 min) and Gezer ID is connected.
     * - Returns `null` (0 network calls) when caches are already fresh.
     */
    suspend fun syncIfStale(
        lastKnownExamSyncMs: Long,
        lastKnownBgu4uSyncMs: Long,
    ): ExamSyncOutcome? {
        val now = clockMs()
        val hasGezerId = credentialProvider.hasGezerIdFlow.first()
        val effectiveExamSyncMs = maxOf(lastKnownExamSyncMs, _lastSessionSyncedAtMs.value)
        val effectiveBgu4uSyncMs = maxOf(lastKnownBgu4uSyncMs, _lastBgu4uSessionSyncedAtMs.value)

        val isExamStale = effectiveExamSyncMs == 0L || (now - effectiveExamSyncMs) > GEZER_MOBITTI_STALE_MS
        if (isExamStale) {
            return syncNow()
        }

        val isBgu4uStale = hasGezerId &&
            (effectiveBgu4uSyncMs == 0L || (now - effectiveBgu4uSyncMs) > BGU4U_STALE_MS)
        if (isBgu4uStale) {
            val bgu4uRes = syncBgu4uSoft()
            return ExamSyncOutcome(
                hasGezerId = true,
                bgu4uResult = bgu4uRes,
                syncedAtMs = effectiveExamSyncMs,
            )
        }
        return null
    }

    /**
     * Runs a single-flight full exam sync (Gezer + Mobitti + soft BGU4U if Gezer ID is set,
     * otherwise Mobitti-only). Concurrent callers await the same in-flight job.
     */
    suspend fun syncNow(): ExamSyncOutcome {
        val deferred = mutex.withLock {
            inFlightFullSync?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
                executeFullSync()
            }.also { job ->
                inFlightFullSync = job
                job.invokeOnCompletion {
                    if (inFlightFullSync === job) {
                        inFlightFullSync = null
                    }
                }
            }
        }
        return deferred.await()
    }

    /**
     * Runs a single-flight soft BGU4U transcript/grades sync (for fallback grades & distributions).
     */
    suspend fun syncBgu4uSoft(): Result<Bgu4uSyncResult> {
        val deferred = mutex.withLock {
            inFlightBgu4uSync?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
                val res = bgu4uRepository.syncTranscriptAndGrades()
                if (res.isSuccess) {
                    _lastBgu4uSessionSyncedAtMs.value = clockMs()
                }
                res
            }.also { job ->
                inFlightBgu4uSync = job
                job.invokeOnCompletion {
                    if (inFlightBgu4uSync === job) {
                        inFlightBgu4uSync = null
                    }
                }
            }
        }
        return deferred.await()
    }

    fun recordGezerConnectSuccess(syncedAtMs: Long = clockMs()) {
        _lastSessionSyncedAtMs.value = maxOf(_lastSessionSyncedAtMs.value, syncedAtMs)
    }

    fun resetSessionState() {
        _lastSessionSyncedAtMs.value = 0L
        _lastBgu4uSessionSyncedAtMs.value = 0L
        inFlightFullSync?.cancel()
        inFlightFullSync = null
        inFlightBgu4uSync?.cancel()
        inFlightBgu4uSync = null
    }

    private suspend fun executeFullSync(): ExamSyncOutcome {
        val hasGezerId = credentialProvider.hasGezerIdFlow.first()
        return if (hasGezerId) {
            val (gezerResult, mobittiResult, bgu4uResult) = coroutineScope {
                val gezerDeferred = async { gezerRepository.syncExams(includeHistory = true) }
                val mobittiDeferred = async { mobittiRepository.syncExams() }
                val bgu4uDeferred = async { bgu4uRepository.syncTranscriptAndGrades() }
                Triple(gezerDeferred.await(), mobittiDeferred.await(), bgu4uDeferred.await())
            }
            val now = clockMs()
            if (gezerResult.isSuccess || mobittiResult.isSuccess) {
                _lastSessionSyncedAtMs.value = now
            }
            if (bgu4uResult.isSuccess) {
                _lastBgu4uSessionSyncedAtMs.value = now
            }
            ExamSyncOutcome(
                hasGezerId = true,
                gezerResult = gezerResult,
                mobittiResult = mobittiResult,
                bgu4uResult = bgu4uResult,
                syncedAtMs = if (gezerResult.isSuccess || mobittiResult.isSuccess) now else 0L,
            )
        } else {
            val mobittiResult = mobittiRepository.syncExams()
            val now = clockMs()
            if (mobittiResult.isSuccess) {
                _lastSessionSyncedAtMs.value = now
            }
            ExamSyncOutcome(
                hasGezerId = false,
                mobittiResult = mobittiResult,
                syncedAtMs = if (mobittiResult.isSuccess) now else 0L,
            )
        }
    }

    companion object {
        const val GEZER_MOBITTI_STALE_MS: Long = 5L * 60L * 1000L
        const val BGU4U_STALE_MS: Long = 15L * 60L * 1000L
    }
}

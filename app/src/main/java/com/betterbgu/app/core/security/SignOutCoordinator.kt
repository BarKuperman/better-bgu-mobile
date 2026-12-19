package com.betterbgu.app.core.security

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * Ordered steps executed during account sign-out.
 *
 * Policy: Sign-out clears all account-scoped data and app-private downloads (offline videos,
 * partial downloads, subtitles, offline course files, and caches) so no orphaned files remain
 * without a Room index and no data leaks across accounts. User-exported files in public
 * `Movies/BetterBGU/` and `Downloads/BetterBGU/` are never touched.
 */
interface SignOutActions {
    /**
     * Step 1: Cancel and stop all account-specific background workers and in-flight transfers
     * before modifying files or database rows.
     */
    suspend fun stopBackgroundWork()

    /**
     * Step 2: Remove all app-private offline videos, partial files, subtitles, offline course
     * files, and temporary/thumbnail caches. Must not touch user-exported files.
     */
    suspend fun clearAppPrivateOfflineStorage()

    /**
     * Step 3: Clear all account-scoped Room database tables atomically.
     */
    suspend fun clearDatabase()

    /**
     * Step 4: Clear cached API tokens, session cookies, and encrypted credentials.
     */
    suspend fun clearAuthState()
}

/**
 * Application-scoped orchestrator for sign-out cleanup.
 *
 * Runs cleanup on [appScope] so disappearing screens or ViewModel cancellation (e.g., navigation,
 * rotation, or activity destruction) cannot abort cleanup mid-flight. Always resets [isSigningOut]
 * in `finally` and avoids clearing auth state if earlier cleanup steps fail so the user can retry.
 */
class SignOutCoordinator(
    private val appScope: CoroutineScope,
    private val actions: SignOutActions,
) {
    private val signOutMutex = Mutex()
    private val _isSigningOut = MutableStateFlow(false)
    val isSigningOut: StateFlow<Boolean> = _isSigningOut.asStateFlow()

    @Volatile
    private var activeSignOutDeferred: Deferred<Result<Unit>>? = null

    @Volatile
    private var activeLocalCleanupDeferred: Deferred<Result<Unit>>? = null

    suspend fun signOut(): Result<Unit> {
        val deferred = signOutMutex.withLock {
            activeSignOutDeferred?.takeIf { it.isActive } ?: appScope.async {
                _isSigningOut.value = true
                try {
                    actions.stopBackgroundWork()
                    actions.clearAppPrivateOfflineStorage()
                    actions.clearDatabase()
                    actions.clearAuthState()
                    Result.success(Unit)
                } catch (t: Throwable) {
                    if (t is CancellationException && !appScope.isActive) {
                        throw t
                    }
                    Result.failure(t)
                } finally {
                    _isSigningOut.value = false
                }
            }.also { created ->
                activeSignOutDeferred = created
            }
        }
        return deferred.await()
    }

    /**
     * Clears local account data (background workers, app-private offline storage, and Room
     * tables) without touching active authentication state. Used during account switches after
     * the new account's credentials have been verified so no previous-account data leaks.
     */
    suspend fun clearLocalAccountData(): Result<Unit> {
        val deferred = signOutMutex.withLock {
            val activeSignOut = activeSignOutDeferred?.takeIf { it.isActive }
            activeLocalCleanupDeferred?.takeIf { it.isActive } ?: appScope.async {
                try {
                    activeSignOut?.await()
                    actions.stopBackgroundWork()
                    actions.clearAppPrivateOfflineStorage()
                    actions.clearDatabase()
                    Result.success(Unit)
                } catch (t: Throwable) {
                    if (t is CancellationException && !appScope.isActive) {
                        throw t
                    }
                    Result.failure(t)
                }
            }.also { created ->
                activeLocalCleanupDeferred = created
            }
        }
        return deferred.await()
    }
}

/**
 * Pure-JVM strict directory cleanup helper that verifies targeted files/directories were actually
 * removed instead of silently ignoring `File.deleteRecursively()` returning `false`.
 */
object DirectoryCleaner {
    /**
     * Deletes all entries inside [directory] except top-level entries named in [keepTopLevelNames].
     * When [deleteDirectoryItself] is true and [keepTopLevelNames] is empty, deletes [directory]
     * itself after emptying it.
     *
     * @throws IOException if any targeted file or subdirectory remains on disk.
     */
    fun clearDirectory(
        directory: File,
        keepTopLevelNames: Set<String> = emptySet(),
        deleteDirectoryItself: Boolean = false,
    ) {
        if (!directory.exists()) return
        if (directory.isFile) {
            if (!directory.delete() && directory.exists()) {
                throw IOException("Could not delete offline file: ${directory.name}")
            }
            return
        }
        val children = directory.listFiles()
            ?: throw IOException("Could not inspect offline directory: ${directory.name}")
        val failedNames = mutableListOf<String>()
        for (child in children) {
            if (child.name in keepTopLevelNames) continue
            deleteRecursivelyStrict(child, failedNames)
        }
        if (failedNames.isNotEmpty()) {
            throw IOException("Could not remove ${failedNames.size} offline file(s)")
        }
        if (deleteDirectoryItself && keepTopLevelNames.isEmpty()) {
            if (!directory.delete() && directory.exists()) {
                throw IOException("Could not remove offline directory: ${directory.name}")
            }
        }
    }

    private fun deleteRecursivelyStrict(target: File, failedNames: MutableList<String>) {
        if (target.isDirectory) {
            val children = target.listFiles()
            if (children == null) {
                failedNames += target.name
                return
            }
            for (child in children) {
                deleteRecursivelyStrict(child, failedNames)
            }
        }
        if (target.exists() && !target.delete() && target.exists()) {
            failedNames += target.name
        }
    }
}

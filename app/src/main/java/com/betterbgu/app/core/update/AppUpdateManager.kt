package com.betterbgu.app.core.update

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class UpdatePreferences(
    val enabled: Boolean? = null,
    val lastCheck: Long = 0,
    val dismissed: String? = null,
    val release: Release? = null,
    val verifiedHash: String? = null,
)

internal enum class Transfer { IDLE, DOWNLOADING, PAUSED, VERIFYING, READY }

internal data class UpdateState(
    val prefs: UpdatePreferences = UpdatePreferences(),
    val loaded: Boolean = false,
    val checking: Boolean = false,
    val checkResult: String? = null,
    val transfer: Transfer = Transfer.IDLE,
    val bytes: Long = 0,
    val problem: String? = null,
    val sheet: Boolean = false,
    val launchInstaller: Boolean = false,
) {
    val busy get() = transfer == Transfer.DOWNLOADING || transfer == Transfer.VERIFYING
    val showCard get() = prefs.release != null &&
        (prefs.release.tag != prefs.dismissed || busy || transfer == Transfer.PAUSED)
}

internal class AppUpdateManager(
    private val scope: CoroutineScope,
    private val installed: String,
    directory: File,
    private val read: suspend () -> String?,
    private val write: suspend (String) -> Unit,
    private val verify: (File, Release, String) -> Unit,
    private val client: GitHubReleaseClient = GitHubReleaseClient(),
    private val now: () -> Long = System::currentTimeMillis,
) : DefaultLifecycleObserver {
    private val partial = File(directory, "pending.apk")
    val apk = File(directory, "ready/update.apk")
    private val mutable = MutableStateFlow(UpdateState())
    val state = mutable.asStateFlow()
    private val current get() = mutable.value
    private var foreground = false
    private var transferJob: Job? = null
    private var checkJob: Job? = null
    private var requestedInstall = false
    private var partialHash: String? = null

    init {
        scope.launch {
            val raw = try { read() } catch (_: IOException) { null }
            val saved = raw?.let { runCatching { Json.decodeFromString<UpdatePreferences>(it) }.getOrNull() }
                ?: UpdatePreferences()
            val release = saved.release?.takeIf { AppUpdateRules.newer(it.tag, installed) }
            val ready = withContext(Dispatchers.IO) {
                directory.mkdirs()
                apk.parentFile?.mkdirs()
                partial.delete()
                val keep = release != null && saved.verifiedHash != null && apk.isFile && apk.length() == release.size
                if (!keep) apk.delete()
                keep
            }
            val prefs = saved.copy(release = release, verifiedHash = saved.verifiedHash.takeIf { ready })
            mutable.value = UpdateState(prefs, loaded = true, transfer = if (ready) Transfer.READY else Transfer.IDLE)
            if (prefs != saved) persist(prefs)
            checkWhenDue()
        }
    }

    // UI and lifecycle events run on the main dispatcher. DataStore serializes writes.
    private fun persist(prefs: UpdatePreferences) {
        mutable.update { it.copy(prefs = prefs) }
        scope.launch {
            try {
                write(Json.encodeToString(UpdatePreferences.serializer(), prefs))
            } catch (_: IOException) {
                mutable.update { it.copy(checkResult = "Could not save update preferences.") }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) = enterForeground()
    override fun onStop(owner: LifecycleOwner) = leaveForeground()

    fun enterForeground() {
        foreground = true
        if (current.transfer == Transfer.PAUSED) startTransfer() else checkWhenDue()
    }

    fun leaveForeground() {
        foreground = false
        checkJob?.cancel()
        if (current.transfer == Transfer.DOWNLOADING) {
            mutable.update { it.copy(transfer = Transfer.PAUSED) }
            transferJob?.cancel()
        }
        client.cancel()
    }

    fun setEnabled(enabled: Boolean) {
        persist(current.prefs.copy(enabled = enabled))
        if (enabled) checkWhenDue()
    }

    private fun checkWhenDue() {
        if (AppUpdateRules.due(current.prefs.enabled, current.prefs.lastCheck, now())) check(manual = false)
    }

    fun check(manual: Boolean = true) {
        if (!foreground || !current.loaded || current.checking || current.busy || current.transfer == Transfer.PAUSED) return
        mutable.update { it.copy(checking = true, checkResult = null) }
        persist(current.prefs.copy(lastCheck = now()))
        checkJob = scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { client.latest(installed) }
                val previous = current.prefs.release
                val changed = found != null && !found.sameFile(previous) &&
                    (previous == null || previous.tag == found.tag || AppUpdateRules.newer(found.tag, previous.tag))
                if (changed) {
                    partialHash = null
                    requestedInstall = false
                    persist(current.prefs.copy(release = found, verifiedHash = null))
                    mutable.update { it.copy(transfer = Transfer.IDLE, problem = null, bytes = 0, launchInstaller = false) }
                    withContext(NonCancellable + Dispatchers.IO) {
                        partial.delete()
                        apk.delete()
                    }
                } else if (found != null && found.sameFile(previous)) {
                    persist(current.prefs.copy(release = found))
                }
                if (manual) mutable.update {
                    it.copy(checkResult = if (it.prefs.release == null) "You're up to date." else "Update available.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (manual) mutable.update { it.copy(checkResult = "Could not check GitHub. Try again later.") }
            } finally {
                mutable.update { it.copy(checking = false) }
            }
        }
    }

    fun dismissCard() = persist(current.prefs.copy(dismissed = current.prefs.release?.tag))

    fun showSheet(show: Boolean) {
        if (!show) requestedInstall = false
        mutable.update { it.copy(sheet = show, launchInstaller = false) }
    }

    fun install() {
        if (!foreground || current.checking || current.busy || !current.sheet) return
        requestedInstall = true
        startTransfer()
    }

    fun installerHandled(message: String? = null) {
        requestedInstall = false
        mutable.update { it.copy(launchInstaller = false, problem = message) }
    }

    private fun startTransfer() {
        val release = current.prefs.release ?: return
        val readyHash = current.prefs.verifiedHash
        val previous = transferJob?.takeUnless { it.isCompleted }
        mutable.update {
            it.copy(transfer = if (readyHash == null) Transfer.DOWNLOADING else Transfer.VERIFYING, problem = null)
        }
        transferJob = scope.launch {
            previous?.join() // Let a paused writer close its stream before seeking.
            try {
                val hash = readyHash ?: withContext(Dispatchers.IO) {
                    val expected = client.checksum(release)
                    currentCoroutineContext().ensureActive()
                    if (partialHash != null && expected != partialHash) throw InvalidUpdate()
                    if (partialHash == null && partial.exists() && !partial.delete()) throw IOException()
                    partialHash = expected
                    client.download(release, partial) { bytes -> mutable.update { it.copy(bytes = bytes) } }
                    expected
                }
                mutable.update { it.copy(transfer = Transfer.VERIFYING) }
                withContext(Dispatchers.IO) {
                    val file = if (readyHash == null) partial else apk
                    verify(file, release, hash)
                    if (file == partial && !partial.renameTo(apk)) throw IOException()
                }
                partialHash = null
                persist(current.prefs.copy(verifiedHash = hash))
                mutable.update { it.copy(transfer = Transfer.READY, launchInstaller = requestedInstall && it.sheet) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                val invalid = failure is InvalidUpdate
                if (invalid) {
                    mutable.update { it.copy(transfer = Transfer.VERIFYING) }
                    partialHash = null
                    withContext(Dispatchers.IO) {
                        partial.delete()
                        apk.delete()
                    }
                    persist(current.prefs.copy(verifiedHash = null))
                }
                requestedInstall = false
                mutable.update {
                    it.copy(
                        transfer = if (!invalid && readyHash != null) Transfer.READY else Transfer.IDLE,
                        bytes = if (invalid) 0L else it.bytes,
                        problem = if (invalid) "Verification failed. Check for updates and download again."
                            else "Could not prepare the update. Check your connection and storage, then retry.",
                    )
                }
            }
        }
    }
}

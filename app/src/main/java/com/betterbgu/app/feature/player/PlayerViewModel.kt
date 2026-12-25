package com.betterbgu.app.feature.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.LectureDownloadWorker
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlayerSubtitleOption(
    val id: String,
    val label: String,
    val srclang: String,
    val uri: Uri,
    val isDefault: Boolean,
)

data class PlayerMediaSource(
    val title: String,
    val courseName: String,
    val primaryUri: Uri,
    val dualUri: Uri?,
    val isHls: Boolean,
    val isOfflinePrimary: Boolean,
    val isOfflineDual: Boolean,
    val subtitles: List<PlayerSubtitleOption>,
)

data class PlayerUiState(
    val isLoading: Boolean = true,
    val error: AppError? = null,
    val mediaSource: PlayerMediaSource? = null,
    val initialSeekPositionMs: Long = 0L,
    val resumedBannerMs: Long? = null,
    val defaultSpeed: Float = 1.0f,
    val captionsDefault: Boolean = true,
    val hideSpeakerNames: Boolean = true,
    val audioBoostPercent: Int = 100,
)

class PlayerViewModel(
    private val lectureId: Long,
    private val courseId: Long,
    private val initialTitle: String,
    private val initialCourseName: String,
    private val initialIsDual: Boolean,
    private val initialViewUrl: String?,
    private val repository: MoodleRepository,
    private val downloadCoordinator: DownloadCoordinator,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        loadPlaybackData()
    }

    fun retry() {
        loadPlaybackData()
    }

    private fun loadPlaybackData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            val settings = settingsRepository.currentSettings()
            val savedProgress = repository.getWatchProgress(lectureId)
            val lectureEntity = repository.getLecture(lectureId)
            val courseEntity = repository.getCourse(courseId)

            val resolvedTitle = initialTitle.ifBlank { lectureEntity?.title ?: "Lecture #$lectureId" }
            val resolvedCourseName = initialCourseName.ifBlank { courseEntity?.fullname.orEmpty() }
            val isDualHint = initialIsDual || (lectureEntity?.isDualStream == true)
            val viewUrl = initialViewUrl?.takeIf { it.isNotBlank() } ?: lectureEntity?.viewUrl

            // Check offline downloads first (supports airplane mode playback)
            val offlineMap = downloadCoordinator.getCompletedForLecture(lectureId)
            val offlinePrimary = offlineMap[StreamRole.PRIMARY]
            val offlineDual = offlineMap[StreamRole.DUAL]

            val localPrimaryFile = offlinePrimary?.localFilePath?.let { File(it) }?.takeIf { it.exists() }
            val localDualFile = offlineDual?.localFilePath?.let { File(it) }?.takeIf { it.exists() }

            val needsRemote = localPrimaryFile == null || (isDualHint && localDualFile == null)
            val remoteResult = if (needsRemote) {
                repository.resolveVideoSources(
                    lectureId = lectureId,
                    courseId = courseId,
                    isDual = isDualHint,
                    customViewUrl = viewUrl,
                )
            } else {
                null
            }
            val remoteResolved = remoteResult?.getOrNull()

            val primaryUri: Uri? = when {
                localPrimaryFile != null -> Uri.fromFile(localPrimaryFile)
                remoteResolved != null -> Uri.parse(remoteResolved.primaryUrl)
                localDualFile != null -> Uri.fromFile(localDualFile)
                else -> null
            }

            if (primaryUri == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = AppErrorMapper.from(
                            throwable = remoteResult?.exceptionOrNull(),
                            fallback = "Unable to load lecture video. Check your internet connection or download it for offline playback.",
                            source = ErrorSource.PLAYER,
                        ),
                    )
                }
                return@launch
            }

            val dualUri: Uri? = when {
                localPrimaryFile != null && localDualFile != null -> Uri.fromFile(localDualFile)
                localDualFile != null && primaryUri != Uri.fromFile(localDualFile) -> Uri.fromFile(localDualFile)
                !remoteResolved?.dualUrl.isNullOrBlank() -> Uri.parse(remoteResolved!!.dualUrl)
                else -> null
            }

            val localSubtitles = LectureDownloadWorker.parseLocalSubtitles(
                offlinePrimary?.subtitlePathsJson ?: offlineDual?.subtitlePathsJson,
            ).mapIndexed { index, sub ->
                PlayerSubtitleOption(
                    id = "local_${sub.srclang}_$index",
                    label = sub.label,
                    srclang = sub.srclang,
                    uri = Uri.fromFile(File(sub.localPath)),
                    isDefault = sub.isDefault,
                )
            }

            val subtitles = if (localSubtitles.isNotEmpty()) {
                localSubtitles
            } else {
                remoteResolved?.subtitles.orEmpty().mapIndexed { index, sub ->
                    PlayerSubtitleOption(
                        id = "remote_${sub.srclang}_$index",
                        label = sub.label,
                        srclang = sub.srclang,
                        uri = Uri.parse(sub.src),
                        isDefault = sub.isDefault,
                    )
                }
            }

            val resumePosition = if (
                savedProgress != null &&
                savedProgress.positionMs > 15_000L &&
                !savedProgress.isWatched
            ) {
                savedProgress.positionMs
            } else {
                0L
            }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = null,
                    mediaSource = PlayerMediaSource(
                        title = remoteResolved?.title?.takeIf { t -> t.isNotBlank() } ?: resolvedTitle,
                        courseName = remoteResolved?.courseName?.takeIf { c -> c.isNotBlank() } ?: resolvedCourseName,
                        primaryUri = primaryUri,
                        dualUri = dualUri,
                        isHls = (localPrimaryFile == null) && (remoteResolved?.isHls == true),
                        isOfflinePrimary = localPrimaryFile != null,
                        isOfflineDual = localDualFile != null,
                        subtitles = subtitles,
                    ),
                    initialSeekPositionMs = resumePosition,
                    resumedBannerMs = resumePosition.takeIf { pos -> pos > 0L },
                    defaultSpeed = settings.defaultPlaybackSpeed,
                    captionsDefault = settings.captionsDefault,
                    hideSpeakerNames = settings.hideSpeakerNames,
                    audioBoostPercent = settings.defaultAudioBoostPercent,
                )
            }
        }
    }

    fun dismissResumedBanner() {
        _uiState.update { it.copy(resumedBannerMs = null) }
    }

    fun saveWatchProgress(positionMs: Long, durationMs: Long) {
        if (positionMs < 0L || durationMs <= 0L) return
        viewModelScope.launch {
            repository.saveWatchProgress(
                lectureId = lectureId,
                courseId = courseId,
                positionMs = positionMs,
                durationMs = durationMs,
            )
        }
    }

    fun updateAudioBoostSetting(percent: Int) {
        _uiState.update { it.copy(audioBoostPercent = percent.coerceIn(100, 300)) }
    }

    fun saveDefaultSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3.0f)
        _uiState.update { it.copy(defaultSpeed = clamped) }
        viewModelScope.launch {
            settingsRepository.setDefaultPlaybackSpeed(clamped)
        }
    }

    class Factory(
        private val lectureId: Long,
        private val courseId: Long,
        private val initialTitle: String,
        private val initialCourseName: String,
        private val initialIsDual: Boolean,
        private val initialViewUrl: String?,
        private val repository: MoodleRepository,
        private val downloadCoordinator: DownloadCoordinator,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PlayerViewModel(
                lectureId = lectureId,
                courseId = courseId,
                initialTitle = initialTitle,
                initialCourseName = initialCourseName,
                initialIsDual = initialIsDual,
                initialViewUrl = initialViewUrl,
                repository = repository,
                downloadCoordinator = downloadCoordinator,
                settingsRepository = settingsRepository,
            ) as T
        }
    }
}

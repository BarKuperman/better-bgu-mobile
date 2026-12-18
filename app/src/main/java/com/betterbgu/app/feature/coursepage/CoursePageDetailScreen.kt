package com.betterbgu.app.feature.coursepage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CoursePageDetailUiState(
    val module: CoursePageModuleEntity? = null,
    val courseName: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class CoursePageDetailViewModel(
    private val courseId: Long,
    private val cmId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class LocalUi(
        val isLoading: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private val localUi = MutableStateFlow(LocalUi())

    val uiState: StateFlow<CoursePageDetailUiState> = combine(
        repository.observeCoursePageModule(courseId, cmId),
        repository.observeCourse(courseId),
        localUi,
    ) { module, course, ui ->
        CoursePageDetailUiState(
            module = module,
            courseName = course?.fullname.orEmpty(),
            isLoading = ui.isLoading,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CoursePageDetailUiState(),
    )

    fun loadIfNeeded() {
        load(forceRefresh = false)
    }

    fun refresh() {
        load(forceRefresh = true)
    }

    private fun load(forceRefresh: Boolean) {
        if (localUi.value.isLoading) return
        viewModelScope.launch {
            localUi.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadCoursePageModuleContent(
                courseId = courseId,
                cmId = cmId,
                forceRefresh = forceRefresh,
            ).fold(
                onSuccess = {
                    localUi.update {
                        it.copy(
                            isLoading = false,
                            snackbarMessage = if (forceRefresh) "Page refreshed" else it.snackbarMessage,
                        )
                    }
                },
                onFailure = { err ->
                    localUi.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load page content",
                        )
                    }
                },
            )
        }
    }

    fun consumeSnackbar() {
        localUi.update { it.copy(snackbarMessage = null) }
    }

    class Factory(
        private val courseId: Long,
        private val cmId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CoursePageDetailViewModel(
                courseId = courseId,
                cmId = cmId,
                repository = repository,
            ) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursePageDetailScreen(
    viewModel: CoursePageDetailViewModel,
    onNavigateBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.loadIfNeeded()
    }
    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)

    val module = uiState.module
    val title = module?.name?.ifBlank { "Course Page" } ?: "Course Page"
    val moodleUrl = module?.moduleViewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/mod/page/view.php?id=${module?.cmId ?: 0L}"

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        BidiText(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (uiState.courseName.isNotBlank()) {
                            BidiText(
                                text = uiState.courseName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh page")
                    }
                    IconButton(onClick = { openCoursePageUrl(context, moodleUrl) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                    }
                },
            )
        },
    ) { innerPadding ->
        AppRefreshBox(
            isRefreshing = uiState.isLoading && !module?.pageContentHtml.isNullOrBlank(),
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val html = module?.pageContentHtml.orEmpty().ifBlank { module?.descriptionHtml.orEmpty() }
            when {
                uiState.isLoading && html.isBlank() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                html.isBlank() && !uiState.errorMessage.isNullOrBlank() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = uiState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Button(onClick = viewModel::refresh) {
                                Text("Retry")
                            }
                        }
                    }
                }
                else -> {
                    val blocks = remember(html) {
                        MoodleAnnouncementParsers.parseHtmlBlocks(
                            html = html,
                            baseUrl = MoodleHttpClient.BASE_URL,
                        )
                    }
                    ReadableWidthContainer(
                        maxWidth = 760.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (!uiState.errorMessage.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = uiState.errorMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }

                            BidiText(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )

                            SelectionContainer {
                                HtmlBlocksRenderer(
                                    blocks = blocks,
                                    onLinkClick = { url -> openCoursePageUrl(context, url) },
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

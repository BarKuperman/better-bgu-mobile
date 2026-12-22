package com.betterbgu.app.feature.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.BuildConfig
import com.betterbgu.app.core.notifications.BackgroundSyncScheduleRules
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenStorageManager: () -> Unit,
    onOpenApiErrorLogs: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val windowLayout = LocalWindowLayoutInfo.current
    val useTwoPane = SettingsRules.supportsTwoPane(windowLayout.widthDp)
    val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var selectedCategoryName by rememberSaveable { mutableStateOf(SettingsCategory.APPEARANCE.name) }
    val selectedCategory = remember(selectedCategoryName) {
        SettingsCategory.entries.firstOrNull { it.name == selectedCategoryName } ?: SettingsCategory.APPEARANCE
    }
    var isViewingPhoneDetail by rememberSaveable { mutableStateOf(false) }

    var showSignOutDialog by remember { mutableStateOf(false) }
    var showUpdatePasswordDialog by remember { mutableStateOf(false) }
    var showUpdateIdDialog by remember { mutableStateOf(false) }
    var showClearIdDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.passwordUpdateSuccessCount) {
        if (uiState.passwordUpdateSuccessCount > 0) {
            showUpdatePasswordDialog = false
        }
    }

    LaunchedEffect(uiState.gezerIdUpdateSuccessCount) {
        if (uiState.gezerIdUpdateSuccessCount > 0) {
            showUpdateIdDialog = false
        }
    }

    AppSnackbarEffect(
        event = uiState.snackbarEvent,
        onConsumed = viewModel::consumeSnackbarEvent,
        hostState = snackbarHostState,
    )

    val handleBack: () -> Unit = {
        when (SettingsRules.resolveBackAction(useTwoPane, isViewingPhoneDetail)) {
            SettingsBackAction.RETURN_TO_HUB -> isViewingPhoneDetail = false
            SettingsBackAction.EXIT_SETTINGS -> onNavigateBack?.invoke()
        }
    }

    BackHandler(enabled = !useTwoPane && isViewingPhoneDetail) {
        isViewingPhoneDetail = false
    }

    val topBarTitle = if (!useTwoPane && isViewingPhoneDetail) {
        selectedCategory.title
    } else {
        "Settings"
    }

    val showBackButton = onNavigateBack != null || (!useTwoPane && isViewingPhoneDetail)
    val appVersionLabel = remember {
        val cleanVersion = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
        "Better BGU v$cleanVersion"
    }

    val openCategoryDetail: (SettingsCategory) -> Unit = { category ->
        selectedCategoryName = category.name
        if (!useTwoPane) {
            isViewingPhoneDetail = true
        }
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = handleBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = topBarTitle,
                        style = if (!useTwoPane && isViewingPhoneDetail) {
                            MaterialTheme.typography.titleLarge
                        } else {
                            MaterialTheme.typography.headlineMedium
                        },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        },
    ) { innerPadding ->
        if (useTwoPane) {
            val masterWidth = SettingsRules.masterPaneWidthDp(windowLayout.widthDp).dp
            ListDetailPane(
                listWidth = masterWidth,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                listPane = {
                    SettingsCategoryMasterList(
                        uiState = uiState,
                        supportsDynamicColor = supportsDynamicColor,
                        selectedCategory = selectedCategory,
                        showActiveSelection = true,
                        appVersionLabel = appVersionLabel,
                        onSelectCategory = openCategoryDetail,
                    )
                },
                detailPane = {
                    AnimatedDetailPane(targetKey = selectedCategory) { category ->
                        SettingsTabletDetailPane(
                            category = category,
                            uiState = uiState,
                            supportsDynamicColor = supportsDynamicColor,
                            viewModel = viewModel,
                            onOpenStorageManager = onOpenStorageManager,
                            onOpenApiErrorLogs = onOpenApiErrorLogs,
                            onOpenUpdateId = {
                                viewModel.clearUpdateGezerIdError()
                                showUpdateIdDialog = true
                            },
                            onOpenClearId = { showClearIdDialog = true },
                            onOpenUpdatePassword = {
                                viewModel.clearUpdatePasswordError()
                                showUpdatePasswordDialog = true
                            },
                            onOpenSignOut = { showSignOutDialog = true },
                        )
                    }
                },
            )
        } else {
            ReadableWidthContainer(
                maxWidth = 680.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) {
                AnimatedContent(
                    targetState = if (isViewingPhoneDetail) selectedCategory else null,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(AppMotion.DETAIL_FADE_MS)) togetherWith
                            fadeOut(animationSpec = tween(AppMotion.DETAIL_FADE_MS))
                    },
                    label = "settings_phone_screen",
                    modifier = Modifier.fillMaxSize(),
                ) { detailCategory ->
                    if (detailCategory == null) {
                        SettingsCategoryMasterList(
                            uiState = uiState,
                            supportsDynamicColor = supportsDynamicColor,
                            selectedCategory = null,
                            showActiveSelection = false,
                            appVersionLabel = appVersionLabel,
                            onSelectCategory = openCategoryDetail,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            SettingsCategoryDetailBody(
                                category = detailCategory,
                                uiState = uiState,
                                viewModel = viewModel,
                                onOpenStorageManager = onOpenStorageManager,
                                onOpenApiErrorLogs = onOpenApiErrorLogs,
                                onOpenUpdateId = {
                                    viewModel.clearUpdateGezerIdError()
                                    showUpdateIdDialog = true
                                },
                                onOpenClearId = { showClearIdDialog = true },
                                onOpenUpdatePassword = {
                                    viewModel.clearUpdatePasswordError()
                                    showUpdatePasswordDialog = true
                                },
                                onOpenSignOut = { showSignOutDialog = true },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUpdateIdDialog) {
        UpdateIdDialog(
            hasExistingId = uiState.hasGezerId,
            isUpdating = uiState.isUpdatingGezerId,
            errorMessage = uiState.updateGezerIdError,
            onDismiss = {
                if (!uiState.isUpdatingGezerId) {
                    viewModel.clearUpdateGezerIdError()
                    showUpdateIdDialog = false
                }
            },
            onInputChanged = viewModel::clearUpdateGezerIdError,
            onConfirm = viewModel::updateGezerId,
        )
    }

    if (showClearIdDialog) {
        AlertDialog(
            onDismissRequest = { showClearIdDialog = false },
            title = { Text("Clear ID & cached exams?") },
            text = {
                Text(
                    "Removes your stored ID, Gezer session cookie, cached exam grades, and downloaded exam scan PDFs from this device. Your Moodle account, courses, and downloads will stay signed in.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearIdDialog = false
                        viewModel.clearGezerIdAndExams()
                    },
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearIdDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showUpdatePasswordDialog) {
        UpdatePasswordDialog(
            username = uiState.username,
            isUpdating = uiState.isUpdatingPassword,
            errorMessage = uiState.updatePasswordError,
            onDismiss = {
                if (!uiState.isUpdatingPassword) {
                    viewModel.clearUpdatePasswordError()
                    showUpdatePasswordDialog = false
                }
            },
            onPasswordInputChanged = viewModel::clearUpdatePasswordError,
            onConfirm = viewModel::updatePassword,
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { if (!uiState.isSigningOut) showSignOutDialog = false },
            title = { Text("Sign out of Better BGU?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Signing out removes all account data and app-private downloads from this device:")
                    Text(
                        text = buildString {
                            append("• Encrypted credentials, mobile token, and Moodle session cookies\n")
                            append("• Cached courses, grades, announcements, forums, assignments, quizzes, exams, and Zoom links\n")
                            append("• Watch progress, watchlist, course accent colors, and muted deadlines\n")
                            append("• Active downloads and all app-private offline videos, subtitles, and course files")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (uiState.totalOfflineBytes > 0L || uiState.activeDownloadCount > 0) {
                        val summaryParts = buildList {
                            if (uiState.totalOfflineBytes > 0L) {
                                add("${formatStorageBytes(uiState.totalOfflineBytes)} of offline videos & files will be deleted")
                            }
                            if (uiState.activeDownloadCount > 0) {
                                val count = uiState.activeDownloadCount
                                add("$count queued or active download${if (count == 1) "" else "s"} will be cancelled")
                            }
                        }
                        Text(
                            text = summaryParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = "Files you already exported to your device's Movies or Downloads folders will not be removed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !uiState.isSigningOut,
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut()
                    },
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isSigningOut,
                    onClick = { showSignOutDialog = false },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsCategoryMasterList(
    uiState: SettingsUiState,
    supportsDynamicColor: Boolean,
    selectedCategory: SettingsCategory?,
    showActiveSelection: Boolean,
    appVersionLabel: String,
    onSelectCategory: (SettingsCategory) -> Unit,
) {
    val primaryCategories = SettingsRules.PRIMARY_CATEGORIES

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "account_hero") {
            AccountHeroCard(
                username = uiState.username,
                hasGezerId = uiState.hasGezerId,
                selected = showActiveSelection && selectedCategory == SettingsCategory.ACCOUNT,
                showChevron = !showActiveSelection,
                onClick = { onSelectCategory(SettingsCategory.ACCOUNT) },
            )
        }

        item(key = "primary_categories") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                primaryCategories.forEachIndexed { index, category ->
                    val position = when {
                        primaryCategories.size == 1 -> ExpressiveRowPosition.SINGLE
                        index == 0 -> ExpressiveRowPosition.FIRST
                        index == primaryCategories.lastIndex -> ExpressiveRowPosition.LAST
                        else -> ExpressiveRowPosition.MIDDLE
                    }
                    val isSelected = showActiveSelection && selectedCategory == category
                    val visual = category.visual()
                    val summary = SettingsRules.categorySummary(
                        category = category,
                        settings = uiState.settings,
                        username = uiState.username,
                        hasGezerId = uiState.hasGezerId,
                        totalOfflineBytes = uiState.totalOfflineBytes,
                        totalCacheBytes = uiState.totalCacheBytes,
                        supportsDynamicColor = supportsDynamicColor,
                    )

                    ExpressiveRowCard(
                        position = position,
                        selected = isSelected,
                        onClick = { onSelectCategory(category) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp),
                        ) {
                            SettingsTonalIconBadge(
                                icon = visual.icon,
                                tint = visual.tint,
                                active = isSelected,
                                large = true,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = category.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!showActiveSelection) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "version_footer") {
            Text(
                text = appVersionLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (showActiveSelection) TextAlign.Start else TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SettingsTabletDetailPane(
    category: SettingsCategory,
    uiState: SettingsUiState,
    supportsDynamicColor: Boolean,
    viewModel: SettingsViewModel,
    onOpenStorageManager: () -> Unit,
    onOpenApiErrorLogs: () -> Unit,
    onOpenUpdateId: () -> Unit,
    onOpenClearId: () -> Unit,
    onOpenUpdatePassword: () -> Unit,
    onOpenSignOut: () -> Unit,
) {
    val visual = category.visual()
    val summary = SettingsRules.categorySummary(
        category = category,
        settings = uiState.settings,
        username = uiState.username,
        hasGezerId = uiState.hasGezerId,
        totalOfflineBytes = uiState.totalOfflineBytes,
        totalCacheBytes = uiState.totalCacheBytes,
        supportsDynamicColor = supportsDynamicColor,
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SettingsTonalIconBadge(
                    icon = visual.icon,
                    tint = visual.tint,
                    large = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth()) {
                SettingsCategoryDetailBody(
                    category = category,
                    uiState = uiState,
                    viewModel = viewModel,
                    onOpenStorageManager = onOpenStorageManager,
                    onOpenApiErrorLogs = onOpenApiErrorLogs,
                    onOpenUpdateId = onOpenUpdateId,
                    onOpenClearId = onOpenClearId,
                    onOpenUpdatePassword = onOpenUpdatePassword,
                    onOpenSignOut = onOpenSignOut,
                )
            }
        }
    }
}

@Composable
private fun SettingsCategoryDetailBody(
    category: SettingsCategory,
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenStorageManager: () -> Unit,
    onOpenApiErrorLogs: () -> Unit,
    onOpenUpdateId: () -> Unit,
    onOpenClearId: () -> Unit,
    onOpenUpdatePassword: () -> Unit,
    onOpenSignOut: () -> Unit,
) {
    when (category) {
        SettingsCategory.APPEARANCE -> AppearanceSettingsSection(
            uiState = uiState,
            viewModel = viewModel,
        )

        SettingsCategory.NOTIFICATIONS -> NotificationsSettingsSection(
            uiState = uiState,
            viewModel = viewModel,
        )

        SettingsCategory.STUDY -> StudySettingsSection(
            uiState = uiState,
            viewModel = viewModel,
        )

        SettingsCategory.STORAGE -> StorageSettingsSection(
            uiState = uiState,
            viewModel = viewModel,
            onOpenStorageManager = onOpenStorageManager,
            onOpenApiErrorLogs = onOpenApiErrorLogs,
        )

        SettingsCategory.ACCOUNT -> AccountSettingsSection(
            uiState = uiState,
            onOpenUpdateId = onOpenUpdateId,
            onOpenClearId = onOpenClearId,
            onOpenUpdatePassword = onOpenUpdatePassword,
            onOpenSignOut = onOpenSignOut,
        )
    }
}

@Composable
private fun UpdateIdDialog(
    hasExistingId: Boolean,
    isUpdating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onInputChanged: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var idNumber by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasExistingId) "Update ID" else "Set ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter your Israeli ID or passport number (ת.ז./דרכון) to verify and connect Gezer exam grades & scans. Stored encrypted on-device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = idNumber,
                    onValueChange = { value ->
                        if (value.length <= 16) {
                            idNumber = value
                            onInputChanged()
                        }
                    },
                    label = { Text("ID / Passport") },
                    leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    singleLine = true,
                    enabled = !isUpdating,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isUpdating && idNumber.isNotBlank()) {
                                onConfirm(idNumber)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BidiText(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUpdating && idNumber.isNotBlank(),
                onClick = { onConfirm(idNumber) },
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying...")
                } else {
                    Text(if (hasExistingId) "Update" else "Verify & Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isUpdating,
                onClick = onDismiss,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun UpdatePasswordDialog(
    username: String?,
    isUpdating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onPasswordInputChanged: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var newPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (!username.isNullOrBlank()) {
                        "Verify your new password for $username. Your offline videos, files, watch progress, and settings will be kept."
                    } else {
                        "Verify your new BGU password. Your offline videos, files, watch progress, and settings will be kept."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        onPasswordInputChanged()
                    },
                    label = { Text("New Password") },
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            enabled = !isUpdating,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                            )
                        }
                    },
                    singleLine = true,
                    enabled = !isUpdating,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isUpdating && newPassword.isNotBlank()) {
                                onConfirm(newPassword)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUpdating && newPassword.isNotBlank(),
                onClick = { onConfirm(newPassword) },
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying...")
                } else {
                    Text("Update")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isUpdating,
                onClick = onDismiss,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun CustomIntervalDialog(
    title: String,
    initialMinutes: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var hoursText by remember(initialMinutes) { mutableStateOf((initialMinutes / 60L).toString()) }
    var minutesText by remember(initialMinutes) { mutableStateOf((initialMinutes % 60L).toString()) }
    val parsedHours = hoursText.toLongOrNull() ?: 0L
    val parsedMinutes = minutesText.toLongOrNull() ?: 0L
    val totalMinutes = parsedHours * 60L + parsedMinutes
    val isValid = totalMinutes >= BackgroundSyncScheduleRules.MIN_INTERVAL_MINUTES &&
        totalMinutes <= BackgroundSyncScheduleRules.MAX_INTERVAL_MINUTES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter any interval from 15 minutes up to 7 days (15 min is Android's minimum for periodic background sync).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = hoursText,
                        onValueChange = { hoursText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Hours") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit).take(4) },
                        label = { Text("Minutes") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!isValid) {
                    Text(
                        text = "Total interval must be between 15 minutes and 7 days (168 hours).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(totalMinutes) },
                enabled = isValid,
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

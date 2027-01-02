package com.betterbgu.app.di

import android.content.Context
import com.betterbgu.app.BuildConfig
import com.betterbgu.app.core.update.ApkInstaller
import com.betterbgu.app.core.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.MediaStoreExporter
import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.MoodleMobileClient
import com.betterbgu.app.core.network.RoomApiErrorLogger
import com.betterbgu.app.core.network.SharedPrefsCookiePersistence
import com.betterbgu.app.core.notifications.AnnouncementNotificationScheduler
import com.betterbgu.app.core.notifications.AttachmentOpener
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

internal data class AppContainerConfig(
    val database: AppDatabase? = null,
    val credentialProvider: CredentialProvider? = null,
    val settingsRepository: SettingsRepository? = null,
    val persistCookies: Boolean = true,
    val moodleBaseUrl: String = MoodleHttpClient.BASE_URL,
    val gezerBaseUrl: String = com.betterbgu.app.core.network.gezer.GezerClient.DEFAULT_BASE_URL,
    val bgu4uPortalBaseUrl: String = com.betterbgu.app.core.network.bgu4u.Bgu4uClient.DEFAULT_PORTAL_BASE_URL,
    val bgu4uReportsBaseUrl: String = com.betterbgu.app.core.network.bgu4u.Bgu4uClient.DEFAULT_REPORTS_BASE_URL,
    val mobittiBaseUrl: String = com.betterbgu.app.core.network.mobitti.MobittiConstants.DEFAULT_BASE_URL,
    val pdfTextExtractor: com.betterbgu.app.core.network.bgu4u.PdfTextExtractor? = null,
    val bguCourseCatalogRemoteClient: com.betterbgu.app.core.bgu4u.BguCourseCatalogRemoteClient? = null,
    val mobileMinSpacingMs: Long = MoodleMobileClient.DEFAULT_MIN_REQUEST_SPACING_MS,
    val mobileWafCooldownMs: Long = MoodleMobileClient.DEFAULT_WAF_COOLDOWN_MS,
    val mobileClockMs: () -> Long = System::currentTimeMillis,
    val appUpdates: AppUpdateManager? = null,
    val databaseHealthCheck: (suspend () -> Result<Unit>)? = null,
)

class AppContainer internal constructor(
    context: Context,
    private val config: AppContainerConfig,
) {
    constructor(context: Context) : this(context, AppContainerConfig())

    private val appContext = context.applicationContext

    val credentialStore: CredentialProvider by lazy {
        config.credentialProvider ?: CredentialStore(appContext)
    }
    val settingsRepository: SettingsRepository by lazy {
        config.settingsRepository ?: SettingsRepository(appContext)
    }

    internal val appUpdates: AppUpdateManager by lazy {
        config.appUpdates ?: AppUpdateManager(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            installed = BuildConfig.VERSION_NAME,
            directory = appContext.filesDir.resolve("updates"),
            read = settingsRepository::readUpdatePreferences,
            write = settingsRepository::saveUpdatePreferences,
            verify = { file, release, hash -> ApkInstaller.verify(appContext, file, release, hash) },
        )
    }

    val cookieJar: MoodleCookieJar by lazy {
        MoodleCookieJar(
            persistence = if (config.persistCookies) SharedPrefsCookiePersistence(appContext) else null,
        )
    }

    val httpClient: OkHttpClient by lazy {
        MoodleHttpClient.create(cookieJar)
    }

    private val databaseLazy = lazy {
        config.database ?: AppDatabase.build(appContext)
    }

    val database: AppDatabase
        get() = databaseLazy.value

    suspend fun checkDatabaseHealth(): Result<Unit> {
        config.databaseHealthCheck?.let { return it() }
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            com.betterbgu.app.core.error.runCatchingCancellable {
                AppDatabase.verifyReadable(database)
            }
        }
    }

    internal fun closeForDatabaseReset() {
        runCatching { applicationScope.cancel() }
        if (databaseLazy.isInitialized()) {
            runCatching { databaseLazy.value.close() }
        }
    }

    val apiErrorLogger: RoomApiErrorLogger by lazy {
        RoomApiErrorLogger(database.apiErrorLogDao())
    }

    val authManager: MoodleAuthManager by lazy {
        MoodleAuthManager(
            httpClient = httpClient,
            cookieJar = cookieJar,
            credentialProvider = credentialStore,
            baseUrl = config.moodleBaseUrl,
            onClearTokenCache = {
                mobileClient.clearCachedToken()
                gezerClient.clearSession()
                bgu4uClient.clearSession()
                mobittiClient.clearCachedToken()
            },
            onAccountSwitchCleanup = { signOutCoordinator.clearLocalAccountData().getOrThrow() },
        )
    }

    val gezerCookieJar: MoodleCookieJar by lazy {
        MoodleCookieJar(
            persistence = if (config.persistCookies) {
                SharedPrefsCookiePersistence(
                    context = appContext,
                    prefsName = "better_bgu_gezer_cookies",
                )
            } else {
                null
            },
        )
    }

    val gezerHttpClient: OkHttpClient by lazy {
        com.betterbgu.app.core.network.gezer.GezerClient.createHttpClient(gezerCookieJar)
    }

    val gezerClient: com.betterbgu.app.core.network.gezer.GezerClient by lazy {
        com.betterbgu.app.core.network.gezer.GezerClient(
            httpClient = gezerHttpClient,
            cookieJar = gezerCookieJar,
            credentialProvider = credentialStore,
            baseUrl = config.gezerBaseUrl,
            errorSink = apiErrorLogger,
        )
    }

    val gezerExamPdfManager: com.betterbgu.app.core.exams.GezerExamPdfManager by lazy {
        com.betterbgu.app.core.exams.GezerExamPdfManager(
            context = appContext,
            gezerClient = gezerClient,
            examDao = database.examDao(),
        )
    }

    val gezerRepository: com.betterbgu.app.core.exams.GezerRepository by lazy {
        com.betterbgu.app.core.exams.GezerRepository(
            database = database,
            gezerClient = gezerClient,
            pdfManager = gezerExamPdfManager,
            credentialProvider = credentialStore,
            onIdCleared = {
                examSyncCoordinator.resetSessionState()
                bgu4uRepository.clearAllLocalData()
                settingsRepository.clearBgu4uUserPreferences()
            },
            onExamGradesChanged = { changedTerms ->
                for ((courseCode, year, semester) in changedTerms) {
                    bgu4uRepository.invalidateDistributionsForCourseTerm(courseCode, year, semester)
                }
            },
        )
    }

    val bgu4uCookieJar: MoodleCookieJar by lazy {
        MoodleCookieJar(
            persistence = if (config.persistCookies) {
                SharedPrefsCookiePersistence(
                    context = appContext,
                    prefsName = "better_bgu_bgu4u_cookies",
                )
            } else {
                null
            },
        )
    }

    val bgu4uHttpClient: OkHttpClient by lazy {
        com.betterbgu.app.core.network.bgu4u.Bgu4uClient.createHttpClient(bgu4uCookieJar)
    }

    val bgu4uClient: com.betterbgu.app.core.network.bgu4u.Bgu4uClient by lazy {
        com.betterbgu.app.core.network.bgu4u.Bgu4uClient(
            httpClient = bgu4uHttpClient,
            cookieJar = bgu4uCookieJar,
            credentialProvider = credentialStore,
            portalBaseUrl = config.bgu4uPortalBaseUrl,
            reportsBaseUrl = config.bgu4uReportsBaseUrl,
            errorSink = apiErrorLogger,
        )
    }

    val mobittiHttpClient: OkHttpClient by lazy {
        com.betterbgu.app.core.network.mobitti.MobittiClient.createHttpClient()
    }

    val mobittiClient: com.betterbgu.app.core.network.mobitti.MobittiClient by lazy {
        com.betterbgu.app.core.network.mobitti.MobittiClient(
            httpClient = mobittiHttpClient,
            credentialProvider = credentialStore,
            baseUrl = config.mobittiBaseUrl,
            errorSink = apiErrorLogger,
        )
    }

    val mobittiRepository: com.betterbgu.app.core.mobitti.MobittiRepository by lazy {
        com.betterbgu.app.core.mobitti.MobittiRepository(
            database = database,
            mobittiClient = mobittiClient,
        )
    }

    val pdfTextExtractor: com.betterbgu.app.core.network.bgu4u.PdfTextExtractor by lazy {
        config.pdfTextExtractor ?: com.betterbgu.app.core.network.bgu4u.AndroidPdfBoxTextExtractor(appContext)
    }

    val bgu4uPdfManager: com.betterbgu.app.core.bgu4u.Bgu4uPdfManager by lazy {
        com.betterbgu.app.core.bgu4u.Bgu4uPdfManager(appContext)
    }

    val bgu4uRepository: com.betterbgu.app.core.bgu4u.Bgu4uRepository by lazy {
        com.betterbgu.app.core.bgu4u.Bgu4uRepository(
            database = database,
            client = bgu4uClient,
            pdfTextExtractor = pdfTextExtractor,
            pdfManager = bgu4uPdfManager,
            onCampusDetected = settingsRepository::setDetectedBgu4uCampus,
        )
    }

    val bguCourseCatalogRepository: com.betterbgu.app.core.bgu4u.BguCourseCatalogRepository by lazy {
        com.betterbgu.app.core.bgu4u.BguCourseCatalogRepository(
            context = appContext,
            settingsRepository = settingsRepository,
            remoteClient = config.bguCourseCatalogRemoteClient
                ?: com.betterbgu.app.core.bgu4u.BguCourseCatalogRemoteClient(),
        )
    }

    val whatIfRepository: com.betterbgu.app.core.bgu4u.WhatIfRepository by lazy {
        com.betterbgu.app.core.bgu4u.WhatIfRepository(
            database = database,
        )
    }

    val examSyncCoordinator: com.betterbgu.app.core.exams.ExamSyncCoordinator by lazy {
        com.betterbgu.app.core.exams.ExamSyncCoordinator(
            scope = applicationScope,
            credentialProvider = credentialStore,
            gezerRepository = gezerRepository,
            mobittiRepository = mobittiRepository,
            bgu4uRepository = bgu4uRepository,
            clockMs = config.mobileClockMs,
        )
    }

    val mobileClient: MoodleMobileClient by lazy {
        MoodleMobileClient(
            httpClient = httpClient,
            credentialProvider = credentialStore,
            errorSink = apiErrorLogger,
            baseUrl = config.moodleBaseUrl,
            minRequestSpacingMs = config.mobileMinSpacingMs,
            wafCooldownMs = config.mobileWafCooldownMs,
            clockMs = config.mobileClockMs,
            onInvalidLogin = { failedPassword, reason ->
                authManager.invalidateIfPasswordMatches(
                    failedPassword = failedPassword,
                    reason = reason,
                )
            },
        )
    }

    /**
     * OkHttpClient for Coil image loading sharing the same MoodleCookieJar and connection pool,
     * authenticating Moodle Mobile `webservice/pluginfile.php` inline images via `wstoken`,
     * and recovering with single-retry silent re-login if `thumb.php` redirects to an HTML login page.
     */
    val imageHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .addInterceptor { chain ->
                var request = chain.request()
                val rawUrl = request.url.toString()
                val hasTokenParam = (0 until request.url.querySize).any { idx ->
                    request.url.queryParameterName(idx).equals("token", ignoreCase = true) &&
                        !request.url.queryParameterValue(idx).isNullOrBlank()
                }
                if (mobileClient.toWebservicePluginFileUrl(rawUrl) != null && !hasTokenParam) {
                    val authedUrl = runBlocking { mobileClient.authenticatePluginFileUrl(rawUrl) }
                    if (authedUrl != rawUrl) {
                        request = request.newBuilder().url(authedUrl).build()
                    }
                }

                val response = chain.proceed(request)
                val isMoodleHost = mobileClient.isSameMoodleOrigin(request.url) &&
                    mobileClient.isSameMoodleOrigin(response.request.url)
                val contentType = response.header("Content-Type").orEmpty()
                val isHtmlRedirect = isMoodleHost && contentType.contains("text/html", ignoreCase = true)
                if (!isHtmlRedirect) {
                    return@addInterceptor response
                }
                authManager.invalidateCachedSesskey()
                val refreshed = runBlocking {
                    authManager.ensureSession().isSuccess
                }
                if (refreshed) {
                    response.close()
                    chain.proceed(request)
                } else {
                    response
                }
            }
            .build()
    }

    /**
     * Cookie-less OkHttpClient for non-Moodle external images loaded by Coil, sharing [httpClient]'s
     * dispatcher and connection pool without ever reading or persisting third-party cookies.
     */
    val externalImageHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .build()
    }

    val imageCallFactory: okhttp3.Call.Factory by lazy {
        com.betterbgu.app.core.network.ScopedImageCallFactory(
            isMoodleOrigin = mobileClient::isSameMoodleOrigin,
            moodleClient = imageHttpClient,
            externalClient = externalImageHttpClient,
        )
    }

    val apiClient: MoodleApiClient by lazy {
        MoodleApiClient(
            httpClient = httpClient,
            authManager = authManager,
            mobileClient = mobileClient,
            baseUrl = config.moodleBaseUrl,
            errorSink = apiErrorLogger,
        )
    }

    val repository: MoodleRepository by lazy {
        MoodleRepository(
            database = database,
            apiClient = apiClient,
        )
    }

    val downloadCoordinator: DownloadCoordinator by lazy {
        DownloadCoordinator(
            context = appContext,
            downloadDao = database.downloadDao(),
            settingsRepository = settingsRepository,
        )
    }

    val mediaStoreExporter: MediaStoreExporter by lazy {
        MediaStoreExporter(
            context = appContext,
            exportFolderModeProvider = { settingsRepository.currentSettings().exportFolderMode },
        )
    }

    val announcementNotificationScheduler: AnnouncementNotificationScheduler by lazy {
        AnnouncementNotificationScheduler(appContext)
    }

    val assignmentReminderScheduler: com.betterbgu.app.core.notifications.AssignmentReminderScheduler by lazy {
        com.betterbgu.app.core.notifications.AssignmentReminderScheduler(appContext)
    }

    val attachmentOpener: AttachmentOpener by lazy {
        AttachmentOpener(
            context = appContext,
            httpClient = httpClient,
            mobileClient = mobileClient,
            authManager = authManager,
        )
    }

    val courseFileManager: com.betterbgu.app.core.files.CourseFileManager by lazy {
        com.betterbgu.app.core.files.CourseFileManager(
            context = appContext,
            httpClient = httpClient,
            authManager = authManager,
            mobileClient = mobileClient,
            courseFileDao = database.courseFileDao(),
            mediaStoreExporter = mediaStoreExporter,
        )
    }

    val storageManager: com.betterbgu.app.core.storage.AppStorageManager by lazy {
        com.betterbgu.app.core.storage.AppStorageManager(
            context = appContext,
            downloadCoordinator = downloadCoordinator,
            courseFileManager = courseFileManager,
            examPdfManager = gezerExamPdfManager,
            bgu4uPdfManager = bgu4uPdfManager,
        )
    }

    /**
     * Application-lifetime scope for operations (such as sign-out cleanup) that must run to
     * completion even after the originating screen or ViewModel leaves composition.
     */
    val applicationScope: kotlinx.coroutines.CoroutineScope by lazy {
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
        )
    }

    val authSessionController: com.betterbgu.app.core.security.AuthSessionController by lazy {
        com.betterbgu.app.core.security.AuthSessionController(
            appScope = applicationScope,
            hasCredentialsFlow = credentialStore.hasCredentialsFlow,
            loginSucceededFlow = authManager.loginSucceeded,
            sessionInvalidatedFlow = authManager.sessionInvalidated,
        )
    }

    val alertScheduleReconciler: com.betterbgu.app.core.notifications.AlertScheduleReconciler by lazy {
        com.betterbgu.app.core.notifications.AlertScheduleReconciler(
            appScope = applicationScope,
            sessionStateFlow = authSessionController.sessionState,
            readSettings = { settingsRepository.currentSettings() },
            hasWatchedForumsOrThreads = { repository.hasWatchedForumsOrThreads() },
            target = object : com.betterbgu.app.core.notifications.AlertScheduleTarget {
                override fun syncAnnouncementsSchedule(enabled: Boolean, intervalMinutes: Long) {
                    announcementNotificationScheduler.syncAnnouncementsSchedule(enabled, intervalMinutes)
                }

                override fun syncForumsSchedule(enabled: Boolean, intervalMinutes: Long) {
                    announcementNotificationScheduler.syncForumsSchedule(enabled, intervalMinutes)
                }

                override fun syncGradesSchedule(enabled: Boolean, intervalMinutes: Long) {
                    announcementNotificationScheduler.syncGradesSchedule(enabled, intervalMinutes)
                }

                override fun syncAssignmentRemindersSchedule(enabled: Boolean) {
                    assignmentReminderScheduler.updateSchedule(
                        enabled = enabled,
                        triggerImmediateCheck = false,
                    )
                }
            },
        )
    }

    val signOutCoordinator: com.betterbgu.app.core.security.SignOutCoordinator by lazy {
        com.betterbgu.app.core.security.SignOutCoordinator(
            appScope = applicationScope,
            actions = object : com.betterbgu.app.core.security.SignOutActions {
                override suspend fun stopBackgroundWork() {
                    val cancelInFlightNetwork = {
                        httpClient.dispatcher.cancelAll()
                        imageHttpClient.dispatcher.cancelAll()
                        gezerHttpClient.dispatcher.cancelAll()
                        bgu4uHttpClient.dispatcher.cancelAll()
                        mobittiHttpClient.dispatcher.cancelAll()
                    }
                    announcementNotificationScheduler.cancelAndAwait()
                    assignmentReminderScheduler.cancelAndAwait()
                    downloadCoordinator.cancelAllDownloads(onBeforeAwait = cancelInFlightNetwork)
                    courseFileManager.cancelAllActiveDownloads()
                    cancelInFlightNetwork()
                }

                override suspend fun clearAppPrivateOfflineStorage() {
                    downloadCoordinator.deleteAllDownloads()
                    courseFileManager.clearAllOfflineFiles()
                    gezerExamPdfManager.clearAllExamPdfs()
                    bgu4uPdfManager.clearAllBgu4uPdfs()
                    storageManager.clearTemporaryCache()
                    runCatching {
                        val imageLoader = coil3.SingletonImageLoader.get(appContext)
                        imageLoader.memoryCache?.clear()
                        imageLoader.diskCache?.clear()
                    }
                }

                override suspend fun clearDatabase() {
                    repository.clearAllUserData()
                    settingsRepository.clearAnnouncementPreferences()
                    settingsRepository.clearBgu4uUserPreferences()
                    settingsRepository.setContinueWatchingDismissedAtMs(0L)
                }

                override suspend fun clearAuthState() {
                    examSyncCoordinator.resetSessionState()
                    mobileClient.clearCachedToken()
                    gezerClient.clearSession()
                    bgu4uClient.clearSession()
                    mobittiClient.clearSession()
                    authManager.logout()
                    authSessionController.onSignedOut()
                }
            },
        )
    }

    internal fun closeForTest() {
        runCatching { applicationScope.cancel() }
        runCatching {
            httpClient.dispatcher.cancelAll()
            httpClient.dispatcher.executorService.shutdownNow()
            httpClient.connectionPool.evictAll()
        }
        runCatching {
            gezerHttpClient.dispatcher.cancelAll()
            gezerHttpClient.dispatcher.executorService.shutdownNow()
            gezerHttpClient.connectionPool.evictAll()
        }
        runCatching {
            bgu4uHttpClient.dispatcher.cancelAll()
            bgu4uHttpClient.dispatcher.executorService.shutdownNow()
            bgu4uHttpClient.connectionPool.evictAll()
        }
        runCatching {
            mobittiHttpClient.dispatcher.cancelAll()
            mobittiHttpClient.dispatcher.executorService.shutdownNow()
            mobittiHttpClient.connectionPool.evictAll()
        }
        runCatching {
            config.database?.close() ?: if (databaseLazy.isInitialized()) databaseLazy.value.close() else Unit
        }
    }
}

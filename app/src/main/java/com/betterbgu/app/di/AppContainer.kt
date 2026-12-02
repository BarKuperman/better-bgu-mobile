package com.betterbgu.app.di

import android.content.Context
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.MediaStoreExporter
import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.SharedPrefsCookiePersistence
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.core.settings.SettingsRepository
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val credentialStore: CredentialStore by lazy { CredentialStore(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }

    val cookieJar: MoodleCookieJar by lazy {
        MoodleCookieJar(SharedPrefsCookiePersistence(appContext))
    }

    val httpClient: OkHttpClient by lazy {
        MoodleHttpClient.create(cookieJar)
    }

    val authManager: MoodleAuthManager by lazy {
        MoodleAuthManager(
            httpClient = httpClient,
            cookieJar = cookieJar,
            credentialProvider = credentialStore,
        )
    }

    /**
     * OkHttpClient for Coil image loading sharing the same MoodleCookieJar and connection pool,
     * with automatic single-retry silent re-login if Moodle redirects thumb.php to an HTML login page.
     */
    val imageHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val response = chain.proceed(request)
                val isMoodleHost = request.url.host.contains("moodle.bgu.ac.il", ignoreCase = true)
                val contentType = response.header("Content-Type").orEmpty()
                val isHtmlRedirect = isMoodleHost && contentType.contains("text/html", ignoreCase = true)
                if (!isHtmlRedirect) {
                    return@addInterceptor response
                }
                authManager.invalidateCachedSesskey()
                val refreshed = kotlinx.coroutines.runBlocking {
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

    val apiClient: MoodleApiClient by lazy {
        MoodleApiClient(
            httpClient = httpClient,
            authManager = authManager,
        )
    }

    val database: AppDatabase by lazy {
        AppDatabase.build(appContext)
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
        MediaStoreExporter(appContext)
    }
}

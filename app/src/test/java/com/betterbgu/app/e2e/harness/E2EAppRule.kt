package com.betterbgu.app.e2e.harness

import android.Manifest
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.network.MoodleMobileClient
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.di.AppContainer
import com.betterbgu.app.di.AppContainerConfig
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.server.FakeGezerServer
import com.betterbgu.app.e2e.server.FakeMoodleServer
import com.betterbgu.app.feature.updates.LocalCanAskForUpdates
import com.betterbgu.app.feature.updates.LocalUpdates
import com.betterbgu.app.ui.navigation.AppNavHost
import com.betterbgu.app.ui.navigation.DeepLinkRequest
import com.betterbgu.app.ui.theme.AppWidthClass
import com.betterbgu.app.ui.theme.AppWindowLayoutInfo
import com.betterbgu.app.ui.theme.BetterBguTheme
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.rules.ExternalResource
import org.robolectric.Shadows

/**
 * Shared JUnit rule wiring the full in-memory E2E stack for Better BGU Mobile:
 * - [FakeMoodleServer] + [FakeGezerServer] on loopback `MockWebServer`
 * - Fresh in-memory Room [AppDatabase] (v12)
 * - Fresh [InMemoryCredentialProvider] & [InMemoryPreferencesDataStore]
 * - In-memory [com.betterbgu.app.core.network.MoodleCookieJar] (`persistCookies = false`)
 * - Pre-granted `POST_NOTIFICATIONS` on SDK 35
 * - Deterministic teardown of scopes, OkHttp pools, Room DB, and WorkManager
 */
class E2EAppRule(
    private val mobileWafCooldownMs: Long = MoodleMobileClient.DEFAULT_WAF_COOLDOWN_MS,
    private val mobileClockMs: () -> Long = System::currentTimeMillis,
    private val grantNotificationsPermission: Boolean = true,
) : ExternalResource() {

    lateinit var application: TestBetterBguApplication
        private set
    lateinit var moodleServer: FakeMoodleServer
        private set
    lateinit var gezerServer: FakeGezerServer
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var credentialProvider: InMemoryCredentialProvider
        private set
    lateinit var settingsDataStore: InMemoryPreferencesDataStore
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var appContainer: AppContainer
        private set

    override fun before() {
        resetFileProviderCache()
        application = ApplicationProvider.getApplicationContext()
        if (grantNotificationsPermission) {
            Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }

        moodleServer = FakeMoodleServer().apply { start() }
        gezerServer = FakeGezerServer().apply { start() }

        database = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        credentialProvider = InMemoryCredentialProvider()
        settingsDataStore = InMemoryPreferencesDataStore()
        settingsRepository = SettingsRepository(settingsDataStore)

        appContainer = AppContainer(
            context = application,
            config = AppContainerConfig(
                database = database,
                credentialProvider = credentialProvider,
                settingsRepository = settingsRepository,
                persistCookies = false,
                moodleBaseUrl = moodleServer.baseUrl,
                gezerBaseUrl = gezerServer.baseUrl,
                mobileMinSpacingMs = 0L,
                mobileWafCooldownMs = mobileWafCooldownMs,
                mobileClockMs = mobileClockMs,
            ),
        )
        application.setAppContainerForTest(appContainer)
    }

    override fun after() {
        runCatching { WorkManager.getInstance(application).cancelAllWork() }
        runCatching { appContainer.closeForTest() }
        runCatching { moodleServer.shutdown() }
        runCatching { gezerServer.shutdown() }
        resetFileProviderCache()
    }

    /**
     * AndroidX [androidx.core.content.FileProvider] caches its parsed `PathStrategy` in a static
     * `sCache` map keyed by authority. Under Robolectric, each test gets a fresh temporary
     * `filesDir`, so clearing the cache avoids cross-test stale root paths.
     */
    private fun resetFileProviderCache() {
        runCatching {
            val cacheField = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            cacheField.isAccessible = true
            val cache = cacheField.get(null) as? MutableMap<*, *>
            if (cache != null) {
                synchronized(cache) { cache.clear() }
            }
        }
    }

    /**
     * Seeds an already-authenticated Moodle session in memory and on [moodleServer],
     * ideal for E2E tests that start directly inside the authenticated app shell.
     */
    fun seedAuthenticatedSession(
        username: String = BguFixtures.DEFAULT_USERNAME,
        password: String = BguFixtures.DEFAULT_PASSWORD,
        gezerId: String? = null,
    ) = runBlocking {
        val sessionValue = "seed_session_$username"
        val tokenValue = "SEED_TOKEN_$username"
        moodleServer.seedActiveSession(
            username = username,
            sessionCookieValue = sessionValue,
            tokenValue = tokenValue,
        )
        credentialProvider.saveCredentials(username, password)
        credentialProvider.saveMobileToken(tokenValue)
        credentialProvider.saveMoodleUserId(BguFixtures.DEFAULT_USER_ID)
        if (!gezerId.isNullOrBlank()) {
            credentialProvider.saveGezerId(gezerId)
        }
        val moodleUrl = moodleServer.baseUrl.toHttpUrl()
        val cookie = Cookie.Builder()
            .name("MoodleSession")
            .value(sessionValue)
            .domain(moodleUrl.host)
            .path("/moodle")
            .expiresAt(System.currentTimeMillis() + 86_400_000L)
            .build()
        appContainer.cookieJar.saveFromResponse(moodleUrl, listOf(cookie))
    }

    /**
     * Renders the real [BetterBguTheme] + [AppNavHost] inside a Compose test rule with explicit
     * Phone (`Compact`) or Tablet (`Expanded`) window dimensions.
     */
    @Composable
    internal fun AppRoot(
        widthClass: AppWidthClass = AppWidthClass.COMPACT,
        widthDp: Int = if (widthClass == AppWidthClass.EXPANDED) 1280 else 411,
        heightDp: Int = if (widthClass == AppWidthClass.EXPANDED) 800 else 915,
        pendingDeepLink: DeepLinkRequest? = null,
        onDeepLinkConsumed: () -> Unit = {},
        appUpdates: com.betterbgu.app.core.update.AppUpdateManager? = null,
        canAskForUpdates: Boolean = false,
    ) {
        val settings by appContainer.settingsRepository.settingsFlow
            .collectAsStateWithLifecycle(initialValue = AppSettings())
        BetterBguTheme(settings = settings) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                CompositionLocalProvider(
                    LocalWindowLayoutInfo provides AppWindowLayoutInfo(
                        widthClass = widthClass,
                        widthDp = widthDp,
                        heightDp = heightDp,
                    ),
                    LocalUpdates provides appUpdates,
                    LocalCanAskForUpdates provides canAskForUpdates,
                ) {
                    AppNavHost(
                        appContainer = appContainer,
                        pendingDeepLink = pendingDeepLink,
                        onDeepLinkConsumed = onDeepLinkConsumed,
                    )
                }
            }
        }
    }
}

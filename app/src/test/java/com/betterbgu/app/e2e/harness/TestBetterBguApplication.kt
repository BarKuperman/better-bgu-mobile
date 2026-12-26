package com.betterbgu.app.e2e.harness

import android.util.Log
import androidx.room.Room
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import com.betterbgu.app.BetterBguApplication
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.di.AppContainer
import com.betterbgu.app.di.AppContainerConfig

/**
 * Robolectric [BetterBguApplication] configured via `robolectric.properties`:
 * - Initializes WorkManager with [WorkManagerTestInitHelper] (no background thread leaks)
 * - Uses an in-memory [AppContainer] by default (never touches AndroidKeyStore or disk DB)
 * - Keeps Coil disk cache disabled so tests stay isolated and fast
 * - Allows [E2EAppRule] to swap in a per-test [AppContainer] before launching UI
 */
class TestBetterBguApplication : BetterBguApplication() {

    override fun autoStartAlertReconciler(): Boolean = false

    override fun onCreate() {
        val workConfig = Configuration.Builder()
            .setMinimumLoggingLevel(Log.ERROR)
            .setExecutor(SynchronousExecutor())
            .build()
        runCatching {
            WorkManagerTestInitHelper.initializeTestWorkManager(this, workConfig)
        }
        super.onCreate()
    }

    override fun createAppContainer(): AppContainer {
        val inMemoryDb = Room.inMemoryDatabaseBuilder(this, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return AppContainer(
            context = this,
            config = AppContainerConfig(
                database = inMemoryDb,
                credentialProvider = InMemoryCredentialProvider(),
                settingsRepository = SettingsRepository(InMemoryPreferencesDataStore()),
                persistCookies = false,
                mobileMinSpacingMs = 0L,
            ),
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { appContainer.imageCallFactory }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.10)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
    }
}

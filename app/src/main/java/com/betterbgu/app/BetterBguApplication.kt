package com.betterbgu.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.download.DownloadPaths
import com.betterbgu.app.core.download.LectureDownloadWorker
import com.betterbgu.app.di.AppContainer

open class BetterBguApplication : Application(), SingletonImageLoader.Factory {

    lateinit var appContainer: AppContainer
        private set

    protected open fun createAppContainer(): AppContainer = AppContainer(this)

    protected open fun autoStartAlertReconciler(): Boolean = true

    internal fun setAppContainerForTest(container: AppContainer) {
        appContainer = container
    }

    fun resetDatabaseAndRecreateContainer(): Result<Unit> = runCatching {
        appContainer.closeForDatabaseReset()
        AppDatabase.deleteDatabaseFiles(this)
        appContainer = createAppContainer()
        if (autoStartAlertReconciler()) {
            appContainer.alertScheduleReconciler
        }
    }

    internal fun rebindProcessLifecycleObservers(
        previousUpdates: com.betterbgu.app.core.update.AppUpdateManager?,
    ) {
        if (!BuildConfig.DEBUG) {
            val lifecycle = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle
            previousUpdates?.let { lifecycle.removeObserver(it) }
            lifecycle.addObserver(appContainer.appUpdates)
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContainer = createAppContainer()
        if (!BuildConfig.DEBUG) {
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(appContainer.appUpdates)
        }
        createNotificationChannels()
        DownloadPaths.ensureNomedia(this)
        if (autoStartAlertReconciler()) {
            // Start application-scoped schedule reconciler for startup & post-login restoration
            appContainer.alertScheduleReconciler
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { appContainer.imageCallFactory }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                // Store thumbnails in filesDir so Android does not wipe them as temp cache
                DiskCache.Builder()
                    .directory(filesDir.resolve(com.betterbgu.app.core.storage.AppStorageManager.THUMBNAIL_CACHE_DIR_NAME))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(150)
            .build()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val downloadChannel = NotificationChannel(
            LectureDownloadWorker.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.download_channel_description)
            setShowBadge(false)
        }
        val announcementsChannel = NotificationChannel(
            com.betterbgu.app.core.notifications.AnnouncementSyncWorker.ANNOUNCEMENTS_CHANNEL_ID,
            getString(R.string.announcements_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.announcements_channel_description)
            setShowBadge(true)
        }
        val forumsChannel = NotificationChannel(
            com.betterbgu.app.core.notifications.AnnouncementSyncWorker.FORUMS_CHANNEL_ID,
            getString(R.string.forums_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.forums_channel_description)
            setShowBadge(true)
        }
        val assignmentsChannel = NotificationChannel(
            com.betterbgu.app.core.notifications.AssignmentReminderWorker.ASSIGNMENTS_CHANNEL_ID,
            getString(R.string.assignments_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.assignments_channel_description)
            setShowBadge(true)
        }
        val gradesChannel = NotificationChannel(
            com.betterbgu.app.core.notifications.AnnouncementSyncWorker.GRADES_CHANNEL_ID,
            getString(R.string.grades_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.grades_channel_description)
            setShowBadge(true)
        }
        manager.createNotificationChannel(downloadChannel)
        manager.createNotificationChannel(announcementsChannel)
        manager.createNotificationChannel(forumsChannel)
        manager.createNotificationChannel(assignmentsChannel)
        manager.createNotificationChannel(gradesChannel)
    }
}

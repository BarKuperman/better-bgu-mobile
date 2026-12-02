package com.betterbgu.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.betterbgu.app.core.download.DownloadPaths
import com.betterbgu.app.core.download.LectureDownloadWorker
import com.betterbgu.app.di.AppContainer

class BetterBguApplication : Application(), SingletonImageLoader.Factory {

    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        createNotificationChannels()
        DownloadPaths.ensureNomedia(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { appContainer.httpClient }))
            }
            .crossfade(true)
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
        manager.createNotificationChannel(downloadChannel)
    }
}

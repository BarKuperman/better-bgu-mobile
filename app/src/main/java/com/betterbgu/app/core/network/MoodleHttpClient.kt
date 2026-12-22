package com.betterbgu.app.core.network

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object MoodleHttpClient {
    const val BASE_URL = "https://moodle.bgu.ac.il/moodle"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; BetterBGU) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun create(cookieJar: MoodleCookieJar): OkHttpClient {
        return OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .followRedirects(true)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
                chain.proceed(request)
            }
            .build()
    }
}

/**
 * Routes Moodle-origin image requests through [moodleClient] (preserving Moodle cookies,
 * `wstoken` pluginfile auth, and silent re-login retry) while routing all external image
 * requests through cookie-less [externalClient] so third-party hosts embedded in forum posts
 * or course pages can never read or persist tracking cookies in `MoodleCookieJar`.
 */
class ScopedImageCallFactory(
    private val isMoodleOrigin: (HttpUrl) -> Boolean,
    private val moodleClient: Call.Factory,
    private val externalClient: Call.Factory,
) : Call.Factory {
    override fun newCall(request: Request): Call {
        return if (isMoodleOrigin(request.url)) {
            moodleClient.newCall(request)
        } else {
            externalClient.newCall(request)
        }
    }
}

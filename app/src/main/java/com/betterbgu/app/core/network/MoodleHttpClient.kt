package com.betterbgu.app.core.network

import okhttp3.OkHttpClient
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

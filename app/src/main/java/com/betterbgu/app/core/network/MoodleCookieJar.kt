package com.betterbgu.app.core.network

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

interface CookiePersistence {
    fun load(): List<PersistedCookie>
    fun save(cookies: List<PersistedCookie>)
    fun clear()
}

@Serializable
data class PersistedCookie(
    val name: String,
    val value: String,
    val expiresAt: Long,
    val domain: String,
    val path: String,
    val secure: Boolean,
    val httpOnly: Boolean,
    val hostOnly: Boolean,
) {
    fun toOkHttpCookie(): Cookie {
        val builder = Cookie.Builder()
            .name(name)
            .value(value)
            .expiresAt(expiresAt)
            .path(path)
        if (hostOnly) builder.hostOnlyDomain(domain) else builder.domain(domain)
        if (secure) builder.secure()
        if (httpOnly) builder.httpOnly()
        return builder.build()
    }

    companion object {
        fun fromOkHttpCookie(cookie: Cookie): PersistedCookie = PersistedCookie(
            name = cookie.name,
            value = cookie.value,
            expiresAt = cookie.expiresAt,
            domain = cookie.domain,
            path = cookie.path,
            secure = cookie.secure,
            httpOnly = cookie.httpOnly,
            hostOnly = cookie.hostOnly,
        )
    }
}

class SharedPrefsCookiePersistence(
    context: Context,
    prefsName: String = "better_bgu_moodle_cookies",
) : CookiePersistence {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<PersistedCookie> {
        val raw = prefs.getString(KEY_COOKIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PersistedCookie>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(cookies: List<PersistedCookie>) {
        val raw = json.encodeToString(cookies)
        prefs.edit().putString(KEY_COOKIES, raw).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY_COOKIES).apply()
    }

    companion object {
        private const val KEY_COOKIES = "cookies_json"
    }
}

/**
 * Thread-safe CookieJar that persists Moodle session cookies across app restarts
 * while remaining usable in-memory for JVM unit tests.
 */
class MoodleCookieJar(
    private val persistence: CookiePersistence? = null,
) : CookieJar {

    private val cookieStore = ConcurrentHashMap<String, Cookie>()

    init {
        val now = System.currentTimeMillis()
        persistence?.load()?.forEach { persisted ->
            val cookie = persisted.toOkHttpCookie()
            if (cookie.expiresAt > now) {
                cookieStore[cookieKey(cookie)] = cookie
            }
        }
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        var changed = false
        for (cookie in cookies) {
            val key = cookieKey(cookie)
            if (cookie.expiresAt <= now || cookie.value.equals("deleted", ignoreCase = true)) {
                if (cookieStore.remove(key) != null) {
                    changed = true
                }
            } else {
                cookieStore[key] = cookie
                changed = true
            }
        }
        if (changed) {
            persistSnapshot()
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val expiredKeys = mutableListOf<String>()
        val matching = mutableListOf<Cookie>()

        for ((key, cookie) in cookieStore) {
            if (cookie.expiresAt <= now) {
                expiredKeys.add(key)
            } else if (cookie.matches(url)) {
                matching.add(cookie)
            }
        }
        if (expiredKeys.isNotEmpty()) {
            expiredKeys.forEach { cookieStore.remove(it) }
            persistSnapshot()
        }
        return matching
    }

    @Synchronized
    fun hasCookie(name: String): Boolean {
        val now = System.currentTimeMillis()
        return cookieStore.values.any { it.name == name && it.expiresAt > now }
    }

    @Synchronized
    fun snapshotCookies(): List<Cookie> {
        val now = System.currentTimeMillis()
        return cookieStore.values.filter { it.expiresAt > now }
    }

    @Synchronized
    fun replaceAllFrom(source: MoodleCookieJar) {
        cookieStore.clear()
        for (cookie in source.snapshotCookies()) {
            cookieStore[cookieKey(cookie)] = cookie
        }
        persistSnapshot()
    }

    @Synchronized
    fun clear() {
        cookieStore.clear()
        persistence?.clear()
    }

    private fun persistSnapshot() {
        val now = System.currentTimeMillis()
        val active = cookieStore.values
            .filter { it.expiresAt > now }
            .map { PersistedCookie.fromOkHttpCookie(it) }
        persistence?.save(active)
    }

    private fun cookieKey(cookie: Cookie): String = "${cookie.domain}|${cookie.path}|${cookie.name}"
}

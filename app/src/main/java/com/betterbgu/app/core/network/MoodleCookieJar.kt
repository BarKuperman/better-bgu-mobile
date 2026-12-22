package com.betterbgu.app.core.network

import android.content.Context
import android.content.SharedPreferences
import com.betterbgu.app.core.security.AndroidKeystoreCrypto
import com.betterbgu.app.core.security.StringCipher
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

/**
 * Minimal synchronous key-value storage abstraction so [EncryptedCookiePersistence]
 * can be unit-tested on the JVM without Android framework dependencies.
 */
interface CookieKeyValueStore {
    fun getString(key: String): String?
    fun putEncryptedAndRemoveLegacy(
        ciphertextKey: String,
        ciphertext: String,
        ivKey: String,
        iv: String,
        legacyKey: String,
    )
    fun removeKeys(vararg keys: String)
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

/**
 * Persists session cookies encrypted via [cipher] (AES-256-GCM backed by Android Keystore in
 * production). Transparently migrates and removes any legacy plaintext `cookies_json` entry,
 * never falls back to plaintext writes on crypto failure, and clears corrupt entries fail-closed.
 */
class EncryptedCookiePersistence(
    private val store: CookieKeyValueStore,
    private val cipher: StringCipher,
) : CookiePersistence {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<PersistedCookie> {
        val ciphertext = store.getString(KEY_COOKIES_CIPHERTEXT)
        val iv = store.getString(KEY_COOKIES_IV)
        if (!ciphertext.isNullOrBlank() && !iv.isNullOrBlank()) {
            // Ensure no leftover legacy plaintext key remains alongside encrypted cookies.
            if (store.getString(KEY_LEGACY_COOKIES) != null) {
                store.removeKeys(KEY_LEGACY_COOKIES)
            }
            val decrypted = runCatching {
                val raw = cipher.decrypt(ciphertext, iv)
                json.decodeFromString<List<PersistedCookie>>(raw)
            }.getOrNull()
            if (decrypted != null) {
                return decrypted
            }
            // Corrupt ciphertext or invalidated keystore key: fail closed and clear so app re-logs in cleanly.
            clear()
            return emptyList()
        }

        // One-time migration from legacy plaintext SharedPreferences storage.
        val legacyRaw = store.getString(KEY_LEGACY_COOKIES) ?: return emptyList()
        val parsed = runCatching {
            json.decodeFromString<List<PersistedCookie>>(legacyRaw)
        }.getOrNull()
        if (parsed.isNullOrEmpty()) {
            store.removeKeys(KEY_LEGACY_COOKIES)
            return emptyList()
        }
        val migrated = runCatching {
            val encoded = json.encodeToString(parsed)
            val (encB64, ivB64) = cipher.encrypt(encoded)
            store.putEncryptedAndRemoveLegacy(
                ciphertextKey = KEY_COOKIES_CIPHERTEXT,
                ciphertext = encB64,
                ivKey = KEY_COOKIES_IV,
                iv = ivB64,
                legacyKey = KEY_LEGACY_COOKIES,
            )
            true
        }.getOrDefault(false)
        if (!migrated) {
            clear()
            return emptyList()
        }
        return parsed
    }

    override fun save(cookies: List<PersistedCookie>) {
        if (cookies.isEmpty()) {
            clear()
            return
        }
        val encrypted = runCatching {
            val raw = json.encodeToString(cookies)
            cipher.encrypt(raw)
        }.getOrNull()
        if (encrypted == null) {
            // Never fall back to plaintext persistence if encryption fails.
            clear()
            return
        }
        store.putEncryptedAndRemoveLegacy(
            ciphertextKey = KEY_COOKIES_CIPHERTEXT,
            ciphertext = encrypted.first,
            ivKey = KEY_COOKIES_IV,
            iv = encrypted.second,
            legacyKey = KEY_LEGACY_COOKIES,
        )
    }

    override fun clear() {
        store.removeKeys(KEY_COOKIES_CIPHERTEXT, KEY_COOKIES_IV, KEY_LEGACY_COOKIES)
    }

    companion object {
        const val KEY_COOKIES_CIPHERTEXT = "enc_cookies"
        const val KEY_COOKIES_IV = "enc_cookies_iv"
        const val KEY_LEGACY_COOKIES = "cookies_json"
    }
}

class SharedPrefsCookiePersistence(
    context: Context,
    prefsName: String = "better_bgu_moodle_cookies",
    cipher: StringCipher = AndroidKeystoreCrypto.createCookieCipher(),
) : CookiePersistence {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private val delegate = EncryptedCookiePersistence(
        store = object : CookieKeyValueStore {
            override fun getString(key: String): String? = prefs.getString(key, null)

            override fun putEncryptedAndRemoveLegacy(
                ciphertextKey: String,
                ciphertext: String,
                ivKey: String,
                iv: String,
                legacyKey: String,
            ) {
                prefs.edit()
                    .putString(ciphertextKey, ciphertext)
                    .putString(ivKey, iv)
                    .remove(legacyKey)
                    .commit()
            }

            override fun removeKeys(vararg keys: String) {
                val editor = prefs.edit()
                for (key in keys) {
                    editor.remove(key)
                }
                editor.commit()
            }
        },
        cipher = cipher,
    )

    override fun load(): List<PersistedCookie> = delegate.load()

    override fun save(cookies: List<PersistedCookie>) = delegate.save(cookies)

    override fun clear() = delegate.clear()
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

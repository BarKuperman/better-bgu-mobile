package com.betterbgu.app.core.bgu4u

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface CatalogFetchResult {
    data class Updated(
        val gzipBytes: ByteArray,
        val etag: String?,
    ) : CatalogFetchResult

    data class NotModified(
        val etag: String?,
    ) : CatalogFetchResult

    data object NotAvailable : CatalogFetchResult
}

/**
 * Isolated credential-free HTTP client for fetching updated BGU campus catalogs
 * (`bgu_catalog_bs.json.gz` / `bgu_catalog_eilat.json.gz`) from the `catalog-data` CDN branch.
 *
 * Uses `CookieJar.NO_COOKIES`, `followSslRedirects(false)`, enforces HTTPS host validation
 * against `raw.githubusercontent.com` (for production base URL), supports `If-None-Match` ETags,
 * and caps response size strictly.
 */
class BguCourseCatalogRemoteClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val enforceGitHubHost: Boolean = true,
) {
    private val normalizedBase = baseUrl.trimEnd('/')

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (enforceGitHubHost && (!url.isHttps || url.host != ALLOWED_HOST)) {
                throw IOException("Unexpected catalog host")
            }
            chain.proceed(chain.request())
        }
        .build()

    suspend fun fetchCampusCatalog(
        campus: BguCampus,
        etag: String?,
    ): CatalogFetchResult = withContext(Dispatchers.IO) {
        val url = "$normalizedBase/${campus.assetFileName}"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/gzip, application/octet-stream")
            .header("Accept-Encoding", "identity")
        if (!etag.isNullOrBlank()) {
            reqBuilder.header("If-None-Match", etag)
        }

        client.newCall(reqBuilder.build()).execute().use { response ->
            val responseEtag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
            when (response.code) {
                304 -> CatalogFetchResult.NotModified(etag = responseEtag ?: etag)
                404 -> CatalogFetchResult.NotAvailable
                200 -> {
                    val body = response.body ?: throw IOException("Empty catalog response")
                    val contentLength = body.contentLength()
                    if (contentLength > MAX_COMPRESSED_BYTES) {
                        throw IOException("Catalog exceeds size limit")
                    }
                    val out = ByteArrayOutputStream(
                        if (contentLength > 0) contentLength.toInt() else 64 * 1024,
                    )
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_COMPRESSED_BYTES) {
                                throw IOException("Catalog exceeds size limit")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                    CatalogFetchResult.Updated(
                        gzipBytes = out.toByteArray(),
                        etag = responseEtag,
                    )
                }
                else -> throw IOException("Catalog HTTP ${response.code}")
            }
        }
    }

    companion object {
        const val ALLOWED_HOST = "raw.githubusercontent.com"
        const val DEFAULT_BASE_URL =
            "https://raw.githubusercontent.com/BarKuperman/better-bgu-mobile/catalog-data"
        const val MAX_COMPRESSED_BYTES: Long = 2L * 1024L * 1024L
    }
}

package com.betterbgu.app.core.bgu4u

import android.content.Context
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Loads and caches strictly single-campus BGU historical course catalogs (`Beer-Sheva` OR `Eilat`).
 *
 * - Keeps at most one campus catalog in memory at a time (never combines Beer-Sheva and Eilat).
 * - Serves immediately from the validated local CDN cache (`filesDir/bgu4u_catalog/`) if present,
 *   falling back transparently to the bundled `assets/bgu_catalog_<campus>.json.gz` baseline.
 * - Lazily refreshes only the active campus over CDN (`If-None-Match` ETag) at most once every
 *   [REFRESH_INTERVAL_MS] (7 days) when Historical Search opens; network errors stay silent.
 */
class BguCourseCatalogRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val remoteClient: BguCourseCatalogRemoteClient = BguCourseCatalogRemoteClient(),
    private val nowProvider: () -> Long = System::currentTimeMillis,
) {
    private val loadMutex = Mutex()
    private val refreshMutex = Mutex()

    @Volatile
    private var loadedCatalog: BguCampusCatalog? = null

    private fun cacheDir(): File = File(context.filesDir, CATALOG_CACHE_SUBDIR)

    private fun cachedFileFor(campus: BguCampus): File = File(cacheDir(), campus.assetFileName)

    suspend fun loadCatalog(campus: BguCampus): BguCampusCatalog = withContext(Dispatchers.IO) {
        loadedCatalog?.takeIf { it.campus == campus }?.let { return@withContext it }
        loadMutex.withLock {
            loadedCatalog?.takeIf { it.campus == campus }?.let { return@withLock it }

            // Prefer validated CDN-cached update if available and newer/valid; fall back to bundled asset.
            val cachedFile = cachedFileFor(campus)
            val fromCache = if (cachedFile.isFile && cachedFile.length() > 0L) {
                runCatching {
                    cachedFile.inputStream().use { input ->
                        BguCourseCatalogParser.parseStream(input, campus)
                    }
                }.getOrElse {
                    // Discard corrupted cached copy and fall back cleanly to bundled baseline.
                    runCatching { cachedFile.delete() }
                    null
                }
            } else {
                null
            }

            // Android AAPT2 strips `.gz` and unpacks `.json.gz` assets to `.json` inside the APK,
            // so check both the unpacked `.json` name and the raw `.json.gz` name.
            val assetCandidates = listOf(
                campus.assetFileName.removeSuffix(".gz"),
                campus.assetFileName,
            ).distinct()
            val fromAsset = assetCandidates.firstNotNullOfOrNull { candidate ->
                runCatching {
                    context.assets.open(candidate).use { input ->
                        BguCourseCatalogParser.parseStream(input, campus)
                    }
                }.getOrNull()
            }

            val chosen = selectFresherCatalog(cached = fromCache, bundled = fromAsset)
                ?: error("Missing BGU course catalog asset: ${campus.assetFileName}")

            loadedCatalog = chosen
            chosen
        }
    }

    /**
     * Checks CDN for a newer catalog for [campus] if at least [REFRESH_INTERVAL_MS] has elapsed
     * since the last check (or when [force] is true). Returns the refreshed [BguCampusCatalog]
     * if updated, or `null` if unchanged / skipped / offline. Never throws on network errors.
     */
    suspend fun refreshCatalogIfStale(
        campus: BguCampus,
        force: Boolean = false,
    ): BguCampusCatalog? = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val nowMs = nowProvider()
            val (etag, lastCheckedAtMs) = settingsRepository.readCatalogRemoteMeta(campus)
            if (!force && lastCheckedAtMs > 0L && (nowMs - lastCheckedAtMs) < REFRESH_INTERVAL_MS) {
                return@withLock null
            }

            val result = runCatchingCancellable {
                remoteClient.fetchCampusCatalog(campus = campus, etag = etag)
            }.getOrNull() ?: return@withLock null

            when (result) {
                is CatalogFetchResult.NotModified -> {
                    settingsRepository.saveCatalogRemoteMeta(campus, result.etag, nowMs)
                    null
                }
                CatalogFetchResult.NotAvailable -> {
                    settingsRepository.saveCatalogRemoteMeta(campus, etag, nowMs)
                    null
                }
                is CatalogFetchResult.Updated -> {
                    val parsed = runCatching {
                        BguCourseCatalogParser.parseGzip(result.gzipBytes, campus)
                    }.getOrNull() ?: return@withLock null

                    writeAtomically(cachedFileFor(campus), result.gzipBytes)
                    settingsRepository.saveCatalogRemoteMeta(campus, result.etag, nowMs)

                    loadMutex.withLock {
                        if (loadedCatalog == null || loadedCatalog?.campus == campus) {
                            loadedCatalog = parsed
                        }
                    }
                    parsed
                }
            }
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val dir = target.parentFile ?: return
        dir.mkdirs()
        val part = File(dir, "${target.name}.part")
        if (part.exists()) part.delete()
        try {
            FileOutputStream(part).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
        } finally {
            if (part.exists()) part.delete()
        }
    }

    companion object {
        const val CATALOG_CACHE_SUBDIR = "bgu4u_catalog"
        const val REFRESH_INTERVAL_MS: Long = 7L * 24L * 60L * 60L * 1000L

        internal fun selectFresherCatalog(
            cached: BguCampusCatalog?,
            bundled: BguCampusCatalog?,
        ): BguCampusCatalog? {
            if (cached == null) return bundled
            if (bundled == null) return cached
            // Prefer whichever catalog covers a newer academic year or newer ISO date
            return when {
                bundled.maxYear > cached.maxYear -> bundled
                cached.maxYear > bundled.maxYear -> cached
                bundled.generatedAt > cached.generatedAt -> bundled
                else -> cached
            }
        }
    }
}

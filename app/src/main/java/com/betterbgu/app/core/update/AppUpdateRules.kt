package com.betterbgu.app.core.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val REPOSITORY = "BarKuperman/better-bgu-mobile"

@Serializable
internal data class Release(
    val tag: String,
    val asset: Long,
    val checksumAsset: Long,
    val size: Long,
    val date: String,
    val notes: String,
) {
    val url get() = "https://github.com/$REPOSITORY/releases/tag/$tag"
    fun sameFile(other: Release?) = other != null && tag == other.tag && asset == other.asset &&
        checksumAsset == other.checksumAsset && size == other.size
}

internal object AppUpdateRules {
    private val stable = Regex("""[vV]?(\d+)\.(\d+)\.(\d+)""")
    private val placeholder = Regex("""Manual (release|debug) APK build for Better BGU \([^)]+\)\.""")
    private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version) = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    }

    private fun version(tag: String): Version? {
        val match = stable.matchEntire(tag) ?: return null
        val parts = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
        return Version(parts[0], parts[1], parts[2])
    }

    fun newer(tag: String, installed: String): Boolean {
        val next = version(tag) ?: return false
        val current = version(installed.substringBefore('-')) ?: return false
        return next > current || (next == current && '-' in installed)
    }

    fun due(enabled: Boolean?, last: Long, now: Long) =
        enabled == true && (last == 0L || now < last || now - last >= 86_400_000L)

    private fun JsonObject.field(key: String) = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

    fun latest(json: String, installed: String): Release? {
        val candidates = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }.filter {
            it.field("draft") == "false" && it.field("prerelease") == "false" &&
                newer(it.field("tag_name"), installed)
        }.sortedByDescending { version(it.field("tag_name")) }
        for (item in candidates) {
            val tag = item.field("tag_name")
            val filename = "better-bgu-$tag.apk"
            val assets = item.getValue("assets").jsonArray.map { it.jsonObject }
            val apk = assets.singleOrNull { it.field("name") == filename } ?: continue
            val checksum = assets.singleOrNull { it.field("name") == "$filename.sha256" }
                ?: error("Missing checksum")
            val body = item.field("body").trim()
            return Release(
                tag, apk.field("id").toLong(), checksum.field("id").toLong(), apk.field("size").toLong(),
                item.field("published_at").take(10), body.takeUnless(placeholder::matches).orEmpty(),
            ).also { require(it.asset > 0 && it.checksumAsset > 0 && it.size > 0) }
        }
        return null
    }

    fun compatible(
        tag: String, installed: String, candidate: String?, samePackage: Boolean,
        installedCode: Long, candidateCode: Long, sameSigners: Boolean,
    ): Boolean = samePackage && sameSigners && candidateCode >= installedCode &&
        newer(tag, installed) && candidate != null && version(candidate) == version(tag)
}

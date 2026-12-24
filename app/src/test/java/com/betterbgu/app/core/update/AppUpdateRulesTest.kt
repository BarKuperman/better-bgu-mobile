package com.betterbgu.app.core.update

import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.HtmlInlineSpan
import org.junit.Assert.*
import org.junit.Test

internal fun releaseJson(tag: String = "v1.10.0", notes: String = "New features", suffix: String = "") = """
    {"tag_name":"$tag","draft":false,"prerelease":false,"body":"$notes","published_at":"2026-01-02T12:00:00Z",
     "assets":[{"id":42,"name":"better-bgu-$tag$suffix.apk","size":6},
               {"id":43,"name":"better-bgu-$tag$suffix.apk.sha256"}]}
""".trimIndent()

class AppUpdateRulesTest {
    @Test fun consentAndDailyBoundary() {
        val day = 86_400_000L
        assertFalse(AppUpdateRules.due(null, 0, day))
        assertFalse(AppUpdateRules.due(false, 0, day))
        assertTrue(AppUpdateRules.due(true, 0, day))
        assertFalse(AppUpdateRules.due(true, 10, day + 9))
        assertTrue(AppUpdateRules.due(true, 10, day + 10))
    }

    @Test fun selectsNewestStableVersionByNumbers() {
        val candidates = listOf(
            releaseJson("v1.9.5"), releaseJson("v1.10.0"),
            releaseJson("v2.0.0-beta.4"), releaseJson("v3.0.0", suffix = "-debug"),
            releaseJson("v4.0.0").replace("\"draft\":false", "\"draft\":true"),
            releaseJson("v5.0.0").replace("\"prerelease\":false", "\"prerelease\":true"),
        ).joinToString(",", "[", "]")
        val release = requireNotNull(AppUpdateRules.latest(candidates, "v1.9.0"))
        assertEquals("v1.10.0", release.tag)
        assertEquals("2026-01-02", release.date)
        assertNull(AppUpdateRules.latest(candidates, "1.10.0"))
        assertTrue(AppUpdateRules.newer("v1.10.0", "v1.10.0-beta.2"))
    }

    @Test fun missingChecksumIsAnErrorAndPlaceholderIsHidden() {
        val json = "[${releaseJson(notes = "Manual release APK build for Better BGU (v1.10.0).")}]"
        assertEquals("", AppUpdateRules.latest(json, "1.0.0")?.notes)
        assertTrue(runCatching { AppUpdateRules.latest(json.replace(".sha256", ".txt"), "1.0.0") }.isFailure)
        assertTrue(runCatching { AppUpdateRules.latest("not json", "1.0.0") }.isFailure)
    }

    @Test fun sameDayUpgradeRequiresCorrectPackageVersionAndSigner() {
        fun allowed(code: Long = 10, pkg: Boolean = true, signed: Boolean = true, version: String = "v1.10.0") =
            AppUpdateRules.compatible("v1.10.0", "1.9.0", version, pkg, 10, code, signed)
        assertTrue(allowed())
        assertTrue(allowed(code = 11))
        assertFalse(allowed(code = 9))
        assertFalse(allowed(pkg = false))
        assertFalse(allowed(signed = false))
        assertFalse(allowed(version = "v1.10.0-beta"))
        assertFalse(allowed(version = "v1.9.0"))
    }

    @Test fun notesRenderOnlyBasicMarkdown() {
        val notes = ReleaseNotes.blocks("# חדש\n- **Fix** `code` [Details](https://example.org)\n[bad](javascript:alert)\n<img src=x>")
        assertTrue(notes.first() is HtmlBlock.Heading)
        val spans = (notes[1] as HtmlBlock.BulletItem).spans
        assertEquals(HtmlInlineSpan.Bold("Fix"), spans.first())
        assertTrue(spans.contains(HtmlInlineSpan.Code("code")))
        assertEquals(HtmlInlineSpan.Link("Details", "https://example.org"), spans.last())
        assertTrue(notes.drop(2).all { (it as HtmlBlock.Paragraph).spans.all { span -> span is HtmlInlineSpan.Plain } })
        assertEquals(1000, ReleaseNotes.blocks("- item\n".repeat(1000)).size)
    }
}

package com.yuanguangbb.ledger

import com.yuanguangbb.ledger.domain.update.ReleaseInfo
import com.yuanguangbb.ledger.domain.update.ReleaseJson
import com.yuanguangbb.ledger.domain.update.UpdateDecision
import com.yuanguangbb.ledger.domain.update.UpdatePolicy
import com.yuanguangbb.ledger.domain.update.VersionCompare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private fun release(version: String) = ReleaseInfo(
        version = version,
        tag = "v$version",
        notes = "更新说明",
        apkName = "xiaodian-zhangben-v$version-debug.apk",
        apkUrl = "https://github.com/yuanguangbb-coder/xiaodian-zhangben/releases/download/v$version/app.apk",
    )

    // ---------- 版本比较 ----------

    @Test
    fun compare_twoDigitMinorBeatsSingleDigit() {
        // 0.10.0 必须大于 0.9.0：按数字段比较，不是字符串比较
        assertTrue(VersionCompare.isNewer("0.10.0", "0.9.0"))
        assertTrue(VersionCompare.isNewer("v0.10.0", "0.9.0"))
        assertFalse(VersionCompare.isNewer("0.9.0", "0.10.0"))
    }

    @Test
    fun compare_equalAndShorterVersions() {
        assertEquals(0, VersionCompare.compare("0.9.0", "v0.9.0"))
        assertEquals(0, VersionCompare.compare("1.0", "1.0.0"))
        assertFalse(VersionCompare.isNewer("0.9.0", "0.9.0"))
        assertTrue(VersionCompare.isNewer("0.9.1", "0.9.0"))
    }

    @Test
    fun compare_invalidVersionsAreNotNewer() {
        assertNull(VersionCompare.parse("abc"))
        assertNull(VersionCompare.parse(""))
        assertNull(VersionCompare.parse("0.9.x"))
        assertFalse(VersionCompare.isNewer("abc", "0.9.0"))
        assertFalse(VersionCompare.isNewer("0.10.0", ""))
    }

    // ---------- Release JSON 解析 ----------

    @Test
    fun parseLatest_picksApkAssetAndNormalizesVersion() {
        val json = """
            {
              "tag_name": "v0.10.0",
              "name": "小店账本 v0.10.0",
              "body": "## 更新\n- 加了自动更新提醒",
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
                {"name": "xiaodian-zhangben-v0.10.0-debug.apk", "browser_download_url": "https://example.com/app.apk"}
              ]
            }
        """.trimIndent()
        val info = ReleaseJson.parseLatest(json)
        assertEquals("0.10.0", info?.version)
        assertEquals("v0.10.0", info?.tag)
        assertEquals("xiaodian-zhangben-v0.10.0-debug.apk", info?.apkName)
        assertEquals("https://example.com/app.apk", info?.apkUrl)
        assertTrue(info?.notes?.contains("自动更新提醒") == true)
    }

    @Test
    fun parseLatest_noApkAssetOrBadJsonReturnsNull() {
        val noApk = """{"tag_name":"v0.10.0","body":"","assets":[{"name":"a.zip","browser_download_url":"https://e.com/a.zip"}]}"""
        assertNull(ReleaseJson.parseLatest(noApk))
        assertNull(ReleaseJson.parseLatest("not json"))
        assertNull(ReleaseJson.parseLatest("""{"tag_name":"release-x","assets":[]}"""))
        assertNull(ReleaseJson.parseLatest(""))
    }

    // ---------- 自动检查决策 ----------

    @Test
    fun autoDecision_showsForNewerVersion() {
        val decision = UpdatePolicy.autoDecision(
            currentVersion = "0.9.0",
            release = release("0.10.0"),
            autoEnabled = true,
            ignoredVersion = null,
            lastPromptAtMillis = 0L,
            nowMillis = 1_000_000L,
        )
        assertEquals(UpdateDecision.SHOW, decision)
    }

    @Test
    fun autoDecision_disabledSwitchNeverShows() {
        val decision = UpdatePolicy.autoDecision(
            currentVersion = "0.9.0",
            release = release("0.10.0"),
            autoEnabled = false,
            ignoredVersion = null,
            lastPromptAtMillis = 0L,
            nowMillis = 1_000_000L,
        )
        assertEquals(UpdateDecision.DISABLED, decision)
    }

    @Test
    fun autoDecision_ignoredVersionNeverShowsButNextVersionDoes() {
        val now = 10L * UpdatePolicy.REMIND_INTERVAL_MILLIS
        assertEquals(
            UpdateDecision.IGNORED,
            UpdatePolicy.autoDecision("0.9.0", release("0.10.0"), true, "0.10.0", 0L, now),
        )
        assertEquals(
            UpdateDecision.SHOW,
            UpdatePolicy.autoDecision("0.9.0", release("0.11.0"), true, "0.10.0", 0L, now),
        )
    }

    @Test
    fun autoDecision_within24hTooSoon_exactly24hShows() {
        val last = 5_000_000L
        assertEquals(
            UpdateDecision.TOO_SOON,
            UpdatePolicy.autoDecision(
                "0.9.0", release("0.10.0"), true, null,
                lastPromptAtMillis = last, nowMillis = last + UpdatePolicy.REMIND_INTERVAL_MILLIS - 1,
            ),
        )
        assertEquals(
            UpdateDecision.SHOW,
            UpdatePolicy.autoDecision(
                "0.9.0", release("0.10.0"), true, null,
                lastPromptAtMillis = last, nowMillis = last + UpdatePolicy.REMIND_INTERVAL_MILLIS,
            ),
        )
    }

    @Test
    fun autoDecision_upToDateOrFetchFailed() {
        assertEquals(
            UpdateDecision.UP_TO_DATE,
            UpdatePolicy.autoDecision("0.10.0", release("0.10.0"), true, null, 0L, 1L),
        )
        assertEquals(
            UpdateDecision.UP_TO_DATE,
            UpdatePolicy.autoDecision("0.10.0", null, true, null, 0L, 1L),
        )
    }

    // ---------- 手动检查决策 ----------

    @Test
    fun manualDecision_ignoresIgnoreListAndThrottle() {
        // 手动检查：哪怕这个版本被忽略过、刚提醒过，也要给用户看
        assertEquals(UpdateDecision.SHOW, UpdatePolicy.manualDecision("0.9.0", release("0.10.0")))
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.manualDecision("0.10.0", release("0.10.0")))
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.manualDecision("0.10.0", null))
    }

    // ---------- 说明摘要 ----------

    @Test
    fun notesSummary_trimsAndTruncates() {
        assertEquals("第一行\n\n第二行", UpdatePolicy.notesSummary("  第一行\n\n\n\n第二行  "))
        val long = "长".repeat(500)
        val summary = UpdatePolicy.notesSummary(long, maxChars = 100)
        assertEquals(101, summary.length)
        assertTrue(summary.endsWith("…"))
    }
}

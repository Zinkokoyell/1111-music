package com.zerowaste.music.data.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateManagerTest {

    private class FakePrefs(var storedCheckMs: Long = 0L) : UpdatePrefsStore {
        override fun getLastCheckMs(): Long = storedCheckMs
        override fun setLastCheckMs(ms: Long) {
            storedCheckMs = ms
        }
    }

    private val now = 1_800_000_000_000L

    private val releasesJson = """
        [
          {
            "tag_name": "v0.2.0",
            "name": "Draft",
            "draft": true,
            "assets": [
              { "name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/draft.apk", "size": 50 }
            ]
          },
          {
            "tag_name": "v0.1.2",
            "name": "No APK",
            "draft": false,
            "assets": [
              { "name": "source.zip", "browser_download_url": "https://example.com/source.zip", "size": 10 }
            ]
          },
          {
            "tag_name": "v0.1.1-beta",
            "name": "Beta 0.1.1",
            "draft": false,
            "prerelease": true,
            "body": "Release notes",
            "html_url": "https://github.com/Zinkokoyell/1111-music/releases/tag/v0.1.1-beta",
            "published_at": "2026-12-01T00:00:00Z",
            "assets": [
              { "name": "app-universal.apk", "browser_download_url": "https://example.com/universal.apk", "size": 200 },
              { "name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk", "size": 100 }
            ]
          },
          {
            "tag_name": "v0.1.0",
            "name": "Old",
            "draft": false,
            "assets": [
              { "name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/old.apk", "size": 80 }
            ]
          }
        ]
    """.trimIndent()

    private fun manager(
        prefs: FakePrefs,
        currentNow: Long = now,
        json: String = releasesJson,
        onFetch: () -> Unit = {}
    ): GitHubUpdateManager {
        val dir = Files.createTempDirectory("update-test").toFile()
        return GitHubUpdateManager(
            updatesDir = dir,
            prefs = prefs,
            nowMs = { currentNow },
            fetchReleases = {
                onFetch()
                json
            }
        )
    }

    @Test
    fun `version comparison follows prerelease rank and numeric parts`() {
        assertTrue(GitHubUpdateManager.compareVersions("0.1.0-alpha", "0.1.0-beta") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.1.0-beta", "0.1.0-rc") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.1.0-rc", "0.1.0") < 0)
        assertTrue(GitHubUpdateManager.compareVersions("v0.1.1-beta", "0.1.0-beta") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("v0.2.0", "0.1.9") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.1.0", "v0.1.0") == 0)
        assertTrue(GitHubUpdateManager.compareVersions("0.1.0-beta.2", "0.1.0-beta.1") > 0)
    }

    @Test
    fun `spec examples with debug normalization`() {
        assertTrue(GitHubUpdateManager.compareVersions("v0.1.1-beta", "0.1.0-beta-debug") > 0)
        assertTrue(GitHubUpdateManager.compareVersions("v0.1.0", "0.1.0-beta") > 0)
        assertEquals(
            GitHubUpdateManager.parseVersion("0.1.0-beta"),
            GitHubUpdateManager.parseVersion("0.1.0-beta-debug")
        )
        assertEquals(0, GitHubUpdateManager.compareVersions("0.1.0-beta-debug", "v0.1.0-beta"))
        assertEquals(0, GitHubUpdateManager.compareVersions("v0.1.0-debug", "0.1.0"))
        assertEquals(
            GitHubUpdateManager.parseVersion("0.1.0"),
            GitHubUpdateManager.parseVersion("0.1.0-debug")
        )
    }

    @Test
    fun `selects arm64 apk when multiple apks exist`() {
        val assets = listOf(
            ReleaseAsset("app-universal.apk", "https://example.com/universal.apk", 200L),
            ReleaseAsset("app-arm64-v8a.apk", "https://example.com/arm64.apk", 100L),
            ReleaseAsset("checksums.txt", "https://example.com/checksums.txt", 1L)
        )
        val selected = GitHubUpdateManager.selectApkAsset(assets)
        assertNotNull(selected)
        assertEquals("app-arm64-v8a.apk", selected?.name)
        assertEquals("https://example.com/arm64.apk", selected?.downloadUrl)
    }

    @Test
    fun `falls back to first apk and ignores non apk assets`() {
        val assets = listOf(
            ReleaseAsset("checksums.txt", "https://example.com/checksums.txt", 1L),
            ReleaseAsset("app-universal.apk", "https://example.com/universal.apk", 200L),
            ReleaseAsset("app-x86.apk", "https://example.com/x86.apk", 150L)
        )
        assertEquals("app-universal.apk", GitHubUpdateManager.selectApkAsset(assets)?.name)
        assertNull(GitHubUpdateManager.selectApkAsset(listOf(
            ReleaseAsset("source.zip", "https://example.com/source.zip", 10L)
        )))
        assertNull(GitHubUpdateManager.selectApkAsset(emptyList()))
    }

    @Test
    fun `parses releases skipping drafts and releases without apk`() {
        val releases = GitHubUpdateManager.parseReleases(releasesJson)
        assertEquals(2, releases.size)
        val latest = releases.first()
        assertEquals("v0.1.1-beta", latest.tagName)
        assertEquals("Beta 0.1.1", latest.title)
        assertEquals("Release notes", latest.releaseNotes)
        assertEquals("app-arm64-v8a.apk", latest.apkName)
        assertEquals("https://example.com/arm64.apk", latest.apkUrl)
        assertEquals(100L, latest.apkSizeBytes)
        assertEquals("v0.1.0", releases[1].tagName)
    }

    @Test
    fun `selects first newer release and ignores up to date versions`() {
        val latest = GitHubUpdateManager.selectLatestRelease(releasesJson, "0.1.0-beta-debug")
        assertNotNull(latest)
        assertEquals("v0.1.1-beta", latest?.tagName)
        assertNull(GitHubUpdateManager.selectLatestRelease(releasesJson, "0.1.1-beta"))
        assertNull(GitHubUpdateManager.selectLatestRelease(releasesJson, "0.2.0"))
        assertNull(GitHubUpdateManager.selectLatestRelease("[]", "0.1.0-beta"))
    }

    @Test
    fun `throttle skips network within 24 hours unless forced`() = runBlocking {
        assertTrue(GitHubUpdateManager.shouldSkipCheck(now - 1_000L, now, force = false))
        assertTrue(GitHubUpdateManager.shouldSkipCheck(
            now - GitHubUpdateManager.UPDATE_INTERVAL_MS + 1L, now, force = false
        ))
        assertFalse(GitHubUpdateManager.shouldSkipCheck(
            now - GitHubUpdateManager.UPDATE_INTERVAL_MS, now, force = false
        ))
        assertFalse(GitHubUpdateManager.shouldSkipCheck(now - 1_000L, now, force = true))
        assertFalse(GitHubUpdateManager.shouldSkipCheck(0L, now, force = false))

        val prefs = FakePrefs(now - 23L * 60L * 60L * 1000L)
        var fetches = 0
        val result = manager(prefs, onFetch = { fetches++ }).checkForUpdate(
            "0.1.0-beta-debug",
            force = false
        )
        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
        assertEquals(0, fetches)
        assertEquals(now - 23L * 60L * 60L * 1000L, prefs.storedCheckMs)
    }

    @Test
    fun `check runs after 24 hours and persists timestamp`() = runBlocking {
        val lastCheck = now - GitHubUpdateManager.UPDATE_INTERVAL_MS
        val prefs = FakePrefs(lastCheck)
        var fetches = 0
        val result = manager(prefs, onFetch = { fetches++ }).checkForUpdate(
            "0.1.0-beta-debug",
            force = false
        )
        assertEquals(1, fetches)
        assertTrue(result.isSuccess)
        assertEquals("v0.1.1-beta", result.getOrNull()?.tagName)
        assertEquals("https://example.com/arm64.apk", result.getOrNull()?.apkUrl)
        assertEquals(now, prefs.storedCheckMs)
    }

    @Test
    fun `force bypasses throttle within 24 hours`() = runBlocking {
        val prefs = FakePrefs(now - 1_000L)
        var fetches = 0
        val result = manager(prefs, onFetch = { fetches++ }).checkForUpdate(
            "0.1.0-beta-debug",
            force = true
        )
        assertEquals(1, fetches)
        assertEquals("v0.1.1-beta", result.getOrNull()?.tagName)
        assertEquals(now, prefs.storedCheckMs)
    }

    @Test
    fun `up to date check returns null and records check time`() = runBlocking {
        val prefs = FakePrefs(0L)
        var fetches = 0
        val result = manager(prefs, onFetch = { fetches++ }).checkForUpdate(
            "0.1.1-beta",
            force = false
        )
        assertEquals(1, fetches)
        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
        assertEquals(now, prefs.storedCheckMs)
    }

    @Test
    fun `network failure returns failure without updating throttle timestamp`() = runBlocking {
        val prefs = FakePrefs(0L)
        val dir = Files.createTempDirectory("update-test").toFile()
        val failing = GitHubUpdateManager(
            updatesDir = dir,
            prefs = prefs,
            nowMs = { now },
            fetchReleases = { throw IOException("offline") }
        )
        val result = failing.checkForUpdate("0.1.0-beta-debug", force = true)
        assertTrue(result.isFailure)
        assertEquals("offline", result.exceptionOrNull()?.message)
        assertEquals(0L, prefs.storedCheckMs)
    }
}

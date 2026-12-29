package com.zerowaste.music.data.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long
)

sealed interface UpdateDownloadState {
    data class Downloading(val progress: Float) : UpdateDownloadState
    data class Ready(val file: File) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long
)

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prereleaseRank: Int,
    val prereleaseNumber: Int = 0
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int =
        compareValuesBy(
            this,
            other,
            { it.major },
            { it.minor },
            { it.patch },
            { it.prereleaseRank },
            { it.prereleaseNumber }
        )
}

interface UpdatePrefsStore {
    fun getLastCheckMs(): Long
    fun setLastCheckMs(ms: Long)
}

private class SharedPreferencesUpdatePrefs(context: Context) : UpdatePrefsStore {
    private val prefs = context.getSharedPreferences(
        GitHubUpdateManager.UPDATE_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun getLastCheckMs(): Long =
        prefs.getLong(GitHubUpdateManager.KEY_LAST_CHECK_MS, 0L)

    override fun setLastCheckMs(ms: Long) {
        prefs.edit().putLong(GitHubUpdateManager.KEY_LAST_CHECK_MS, ms).apply()
    }
}

class GitHubUpdateManager(
    private val updatesDir: File,
    private val prefs: UpdatePrefsStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val fetchReleases: suspend () -> String = { fetchReleasesJson() }
) {
    constructor(context: Context) : this(
        updatesDir = File(context.applicationContext.cacheDir, UPDATES_DIR_NAME),
        prefs = SharedPreferencesUpdatePrefs(context.applicationContext),
        nowMs = System::currentTimeMillis,
        fetchReleases = { fetchReleasesJson() }
    )

    suspend fun checkForUpdate(
        currentVersionName: String,
        force: Boolean = false
    ): Result<UpdateReleaseInfo?> {
        val now = nowMs()
        if (shouldSkipCheck(prefs.getLastCheckMs(), now, force)) {
            return Result.success(null)
        }
        return try {
            val body = withContext(Dispatchers.IO) { fetchReleases() }
            prefs.setLastCheckMs(now)
            Result.success(selectLatestRelease(body, currentVersionName))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    fun downloadUpdate(release: UpdateReleaseInfo): Flow<UpdateDownloadState> = flow {
        updatesDir.mkdirs()
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk", true) || file.name.endsWith(".part", true))) {
                file.delete()
            }
        }
        val safeName = release.apkName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .ifBlank { "update.apk" }
            .let { if (it.endsWith(".apk", true)) it else "$it.apk" }
        val target = File(updatesDir, safeName)
        val part = File(updatesDir, "$safeName.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Download failed: HTTP $status")
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            var lastProgress = -1f
            emit(UpdateDownloadState.Downloading(0f))
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val progress = if (total > 0L) {
                            (downloaded.toFloat() / total).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        if (progress - lastProgress >= 0.01f || progress >= 1f) {
                            lastProgress = progress
                            emit(UpdateDownloadState.Downloading(progress))
                        }
                    }
                    output.flush()
                }
            }
            if (downloaded <= 0L) throw IOException("Downloaded file is empty")
            if (!part.renameTo(target)) {
                target.delete()
                if (!part.renameTo(target)) throw IOException("Failed to finalize update file")
            }
            emit(UpdateDownloadState.Downloading(1f))
            emit(UpdateDownloadState.Ready(target))
        } catch (exception: CancellationException) {
            part.delete()
            throw exception
        } catch (exception: Exception) {
            part.delete()
            emit(UpdateDownloadState.Error(exception.message ?: "Update download failed"))
        } finally {
            connection?.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        const val RELEASES_API_URL =
            "https://api.github.com/repos/Zinkokoyell/1111-music/releases?per_page=5"
        const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val UPDATE_PREFS_NAME = "update_prefs"
        const val KEY_LAST_CHECK_MS = "last_update_check_ms"
        const val UPDATES_DIR_NAME = "updates"
        const val FILE_PROVIDER_SUFFIX = ".fileprovider"
        private const val TIMEOUT_MS = 8_000
        private const val USER_AGENT = "ZeroWasteMusic-Updater"

        fun shouldSkipCheck(lastCheckMs: Long, nowMs: Long, force: Boolean): Boolean {
            if (force) return false
            if (lastCheckMs <= 0L) return false
            return nowMs - lastCheckMs < UPDATE_INTERVAL_MS
        }

        fun parseVersion(raw: String): SemanticVersion {
            val trimmed = raw.trim()
            val withoutV = if (trimmed.startsWith("v", true)) trimmed.drop(1) else trimmed
            val withoutDebug = if (withoutV.endsWith("-debug", true)) {
                withoutV.dropLast("-debug".length)
            } else {
                withoutV
            }
            val withoutBuild = withoutDebug.substringBefore('+')
            val core = withoutBuild.substringBefore('-')
            val parts = core.split('.')
            val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
            val prerelease = withoutBuild.substringAfter('-', "").lowercase()
            val rank = when {
                prerelease.isEmpty() -> RANK_STABLE
                prerelease.startsWith("alpha") -> RANK_ALPHA
                prerelease.startsWith("beta") -> RANK_BETA
                prerelease.startsWith("rc") -> RANK_RC
                else -> RANK_ALPHA
            }
            val number = if (prerelease.isEmpty()) {
                0
            } else {
                Regex("(\\d+)$").find(prerelease)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }
            return SemanticVersion(major, minor, patch, rank, number)
        }

        fun compareVersions(a: String, b: String): Int = parseVersion(a).compareTo(parseVersion(b))

        fun selectApkAsset(assets: List<ReleaseAsset>): ReleaseAsset? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null
            return apks.firstOrNull {
                val lower = it.name.lowercase()
                lower.contains("arm64") || lower.contains("aarch64")
            } ?: apks.first()
        }

        fun parseReleases(json: String): List<UpdateReleaseInfo> {
            val array = JSONArray(json)
            val releases = ArrayList<UpdateReleaseInfo>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                val assetsArray = obj.optJSONArray("assets") ?: continue
                val assets = ArrayList<ReleaseAsset>(assetsArray.length())
                for (j in 0 until assetsArray.length()) {
                    val asset = assetsArray.optJSONObject(j) ?: continue
                    val name = asset.stringOrEmpty("name")
                    val url = asset.stringOrEmpty("browser_download_url")
                    if (name.isBlank() || url.isBlank()) continue
                    assets.add(ReleaseAsset(name, url, asset.optLong("size", 0L)))
                }
                val apk = selectApkAsset(assets) ?: continue
                val tag = obj.stringOrEmpty("tag_name").ifBlank { obj.stringOrEmpty("name") }
                if (tag.isBlank()) continue
                val title = obj.stringOrEmpty("name").ifBlank { tag }
                releases.add(
                    UpdateReleaseInfo(
                        tagName = tag,
                        title = title,
                        releaseNotes = obj.stringOrEmpty("body"),
                        htmlUrl = obj.stringOrEmpty("html_url"),
                        publishedAt = obj.stringOrEmpty("published_at"),
                        apkUrl = apk.downloadUrl,
                        apkName = apk.name,
                        apkSizeBytes = apk.size
                    )
                )
            }
            return releases
        }

        fun selectLatestRelease(releasesJson: String, currentVersionName: String): UpdateReleaseInfo? =
            parseReleases(releasesJson).firstOrNull {
                compareVersions(it.tagName, currentVersionName) > 0
            }

        fun canInstallPackages(context: Context): Boolean =
            context.packageManager.canRequestPackageInstalls()

        fun createInstallIntent(context: Context, apkFile: File): Intent {
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + FILE_PROVIDER_SUFFIX,
                apkFile
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        private fun JSONObject.stringOrEmpty(key: String): String =
            if (isNull(key)) "" else optString(key, "")

        private const val RANK_ALPHA = 0
        private const val RANK_BETA = 1
        private const val RANK_RC = 2
        private const val RANK_STABLE = 3

        private fun fetchReleasesJson(): String {
            var connection: HttpURLConnection? = null
            return try {
                connection = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) {
                    throw IOException("GitHub releases request failed: HTTP $status")
                }
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection?.disconnect()
            }
        }
    }
}

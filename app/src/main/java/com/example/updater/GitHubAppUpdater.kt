package com.example.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkAssetName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long
)

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
        val htmlUrl: String?
    ) : AppUpdateUiState

    data class UpdateAvailable(
        val currentVersion: String,
        val release: GitHubReleaseInfo
    ) : AppUpdateUiState

    data class Downloading(
        val release: GitHubReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateUiState

    data class ReadyToInstall(
        val release: GitHubReleaseInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean
    ) : AppUpdateUiState

    data class Error(val message: String, val releasesPageUrl: String? = null) : AppUpdateUiState
}

/**
 * Checks GitHub Releases via the official GitHub REST API, compares semantic versions
 * against BuildConfig.VERSION_NAME, securely downloads release APKs over HTTPS, and
 * invokes Android's standard package installer via FileProvider.
 */
class GitHubAppUpdater(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    fun currentVersionName(): String = BuildConfig.VERSION_NAME
    fun currentVersionCode(): Int = BuildConfig.VERSION_CODE

    fun normalizeRepoSlug(rawInput: String): String? {
        val trimmed = rawInput.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return null

        val candidate = when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> {
                runCatching {
                    val uri = URI(trimmed)
                    val host = uri.host?.lowercase(Locale.US).orEmpty()
                    if (host != "github.com" && host != "www.github.com") return null
                    val segments = uri.path.orEmpty().trim('/').split('/').filter { it.isNotBlank() }
                    if (segments.size < 2) return null
                    "${segments[0]}/${segments[1].removeSuffix(".git")}"
                }.getOrNull()
            }
            else -> {
                val segments = trimmed.split('/').filter { it.isNotBlank() }
                if (segments.size == 2) "${segments[0]}/${segments[1].removeSuffix(".git")}" else null
            }
        } ?: return null

        val slugRegex = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        return candidate.takeIf { slugRegex.matches(it) }
    }

    fun buildReleasesPageUrl(repoSlug: String): String {
        val clean = normalizeRepoSlug(repoSlug) ?: return "https://github.com"
        return "https://github.com/$clean/releases"
    }

    suspend fun checkForUpdate(rawRepoInput: String): AppUpdateUiState = withContext(Dispatchers.IO) {
        val repoSlug = normalizeRepoSlug(rawRepoInput)
            ?: return@withContext AppUpdateUiState.Error(
                message = "Enter a valid GitHub repository (e.g. username/PulsePhone or https://github.com/username/PulsePhone)."
            )

        val releasesPageUrl = buildReleasesPageUrl(repoSlug)
        val latestUrl = "https://api.github.com/repos/$repoSlug/releases/latest"

        runCatching {
            val latestRequest = Request.Builder()
                .url(latestUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PulsePhone-Android-Updater")
                .build()

            val releaseJson: JSONObject? = okHttpClient.newCall(latestRequest).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> JSONObject(resp.body?.string().orEmpty())
                    404 -> null
                    403 -> error("GitHub API rate limit reached. Try again later or open the Releases page.")
                    else -> error("GitHub returned HTTP ${resp.code}.")
                }
            }

            // Fallback: check recent releases list (handles pre-releases when no 'latest' exists)
            val resolvedJson = releaseJson ?: run {
                val listRequest = Request.Builder()
                    .url("https://api.github.com/repos/$repoSlug/releases?per_page=5")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "PulsePhone-Android-Updater")
                    .build()
                okHttpClient.newCall(listRequest).execute().use { resp ->
                    if (resp.code == 404) {
                        error("Repository \"$repoSlug\" not found or is private on GitHub.")
                    }
                    if (!resp.isSuccessful) {
                        error("Unable to fetch releases (HTTP ${resp.code}).")
                    }
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    var firstPublished: JSONObject? = null
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (!obj.optBoolean("draft", false)) {
                            firstPublished = obj
                            break
                        }
                    }
                    firstPublished
                }
            } ?: return@withContext AppUpdateUiState.Error(
                message = "No published release found yet in $repoSlug.",
                releasesPageUrl = releasesPageUrl
            )

            val release = parseReleaseJson(resolvedJson, releasesPageUrl)
            val currentVersion = currentVersionName()

            if (isNewerVersion(release.versionName, currentVersion)) {
                AppUpdateUiState.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = release
                )
            } else {
                AppUpdateUiState.UpToDate(
                    currentVersion = currentVersion,
                    latestVersion = release.versionName,
                    htmlUrl = release.htmlUrl
                )
            }
        }.getOrElse { err ->
            AppUpdateUiState.Error(
                message = err.message ?: "Failed to connect to GitHub Releases.",
                releasesPageUrl = releasesPageUrl
            )
        }
    }

    suspend fun downloadReleaseApk(
        release: GitHubReleaseInfo,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val downloadUrl = release.apkDownloadUrl
            ?: return@withContext Result.failure(IllegalStateException("No APK file is attached to release ${release.tagName}."))

        if (!isTrustedGitHubDownloadUrl(downloadUrl)) {
            return@withContext Result.failure(IllegalStateException("Blocked untrusted download URL."))
        }

        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean up old cached APKs to keep storage tidy
            updatesDir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
                    runCatching { old.delete() }
                }
            }

            val rawName = release.apkAssetName?.takeIf { it.isNotBlank() } ?: "PulsePhone-${release.versionName}.apk"
            val safeFileName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val targetFile = File(updatesDir, safeFileName)

            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "PulsePhone-Android-Updater")
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: error("Empty download response.")
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSizeBytes
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var lastReportAt = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportAt >= 120L || (total > 0 && downloaded >= total)) {
                                lastReportAt = now
                                val progress = if (total > 0) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else -1f
                                onProgress(progress, downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!targetFile.exists() || targetFile.length() < 4L) {
                targetFile.delete()
                error("Downloaded file is incomplete.")
            }

            // Basic APK ZIP signature check (PK\x03\x04)
            val header = ByteArray(4)
            targetFile.inputStream().use { it.read(header) }
            val isZip = header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
            if (!isZip) {
                targetFile.delete()
                error("Downloaded asset is not a valid Android APK package.")
            }

            targetFile
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings(activityContext: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { activityContext.startActivity(intent) }
        }
    }

    fun launchApkInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }
    }

    fun openReleasesPage(activityContext: Context, url: String) {
        runCatching {
            val safeUri = Uri.parse(url)
            if (safeUri.scheme.equals("https", ignoreCase = true)) {
                val intent = Intent(Intent.ACTION_VIEW, safeUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activityContext.startActivity(intent)
            }
        }
    }

    private fun parseReleaseJson(json: JSONObject, fallbackHtmlUrl: String): GitHubReleaseInfo {
        val tagName = json.optString("tag_name").trim()
        val versionName = normalizeVersionString(tagName.ifBlank { json.optString("name") })
        val title = json.optString("name").ifBlank { tagName }
        val notes = json.optString("body").trim()
        val htmlUrl = json.optString("html_url").ifBlank { fallbackHtmlUrl }
        val publishedAt = json.optString("published_at")

        var apkName: String? = null
        var apkUrl: String? = null
        var apkSize = 0L

        val assets = json.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkName = name
                apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                apkSize = asset.optLong("size", 0L)
                // Prefer release APK if multiple APKs are uploaded
                if (name.contains("release", ignoreCase = true)) break
            }
        }

        return GitHubReleaseInfo(
            tagName = tagName.ifBlank { "v$versionName" },
            versionName = versionName,
            releaseTitle = title,
            releaseNotes = notes,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            apkAssetName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize
        )
    }

    private fun isTrustedGitHubDownloadUrl(rawUrl: String): Boolean {
        return runCatching {
            val uri = URI(rawUrl)
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase(Locale.US).orEmpty()
            host == "github.com" ||
                host == "www.github.com" ||
                host == "api.github.com" ||
                host.endsWith(".githubusercontent.com")
        }.getOrDefault(false)
    }

    private fun normalizeVersionString(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    fun isNewerVersion(remoteRaw: String, localRaw: String): Boolean {
        val remoteParts = extractNumericParts(remoteRaw)
        val localParts = extractNumericParts(localRaw)
        if (remoteParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun extractNumericParts(raw: String): List<Int> {
        val normalized = normalizeVersionString(raw)
        return normalized.split('.')
            .mapNotNull { seg -> seg.filter { it.isDigit() }.toIntOrNull() }
    }
}

package com.chethan616.clearpdf

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** Result of an update check: a newer release exists on GitHub. */
data class UpdateInfo(
    /** The release's tag name, e.g. "3.0.0". */
    val latestVersion: String,
    /** Direct link to the release's download page. */
    val downloadUrl: String,
    /** The release's body text, if any. */
    val releaseNotes: String? = null,
)

/**
 * Checks GitHub's latest release for [ArtefactApp/Artefact] and compares it with the app's own
 * version name. Uses only the JDK classes bundled with Android, so no new dependency is added.
 *
 * Returns [UpdateInfo] when a newer release exists, or [null] when the app is up to date or the
 * check cannot run (no network, bad JSON, etc.).
 */
object UpdateChecker {
    private const val GITHUB_API = "https://api.github.com/repos/ArtefactApp/Artefact/releases/latest"
    private const val USER_AGENT = "ArtefactUpdateChecker"

    /** Runs on a dispatcher; returns [UpdateInfo] if a newer release is available. */
    suspend fun checkForUpdate(context: Context): UpdateInfo? =
        withContext(Dispatchers.IO) {
            val currentVersion =
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    ?: return@withContext null

            try {
                val connection = URL(GITHUB_API).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext null
                }

                connection.inputStream.use { stream ->
                    val reader = BufferedReader(InputStreamReader(stream))
                    val response = reader.readText()
                    reader.close()

                    val json = JSONObject(response)
                    val tagName = json.getString("tag_name")
                    val htmlUrl = json.getString("html_url")
                    val body = json.optString("body", null)

                    if (isNewerThan(tagName, currentVersion)) {
                        return@withContext UpdateInfo(tagName, htmlUrl, body.ifBlank { null })
                    }
                }
            } catch (e: Exception) {
                // Network or parsing failure: silently treat as no update.
            }
            return@withContext null
        }

    /**
     * Whether [candidate] (e.g. "3.0.0") is newer than [current] (e.g. "3.0.0-beta.13").
     * Compares major.minor.patch; when those are equal, a plain release beats a pre-release.
     */
    private fun isNewerThan(candidate: String, current: String): Boolean {
        val c = parseVersion(candidate)
        val cu = parseVersion(current)
        return if (c.major != cu.major) c.major > cu.major
        else if (c.minor != cu.minor) c.minor > cu.minor
        else if (c.patch != cu.patch) c.patch > cu.patch
        else c.preRelease.isEmpty() && cu.preRelease.isNotEmpty()
    }

    private data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: String,
    )

    private fun parseVersion(version: String): ParsedVersion {
        val clean = version.trimStart('v')
        val (main, pre) = when {
            clean.contains('-') -> {
                val parts = clean.split('-', limit = 2)
                parts[0] to parts[1]
            }
            else -> clean to ""
        }
        val nums = main.split('.')
        val major = nums.getOrElse(0) { "0" }.toIntOrNull() ?: 0
        val minor = nums.getOrElse(1) { "0" }.toIntOrNull() ?: 0
        val patch = nums.getOrElse(2) { "0" }.toIntOrNull() ?: 0
        return ParsedVersion(major, minor, patch, pre)
    }
}

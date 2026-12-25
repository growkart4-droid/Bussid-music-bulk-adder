package com.example.data.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val Context.updatePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bussid_update_prefs"
)

/**
 * Subset of the GitHub Releases API response used for version checking.
 */
@JsonClass(generateAdapter = true)
data class GitHubReleaseResponse(
    @Json(name = "tag_name") val tagName: String = "",
    @Json(name = "name") val name: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "assets") val assets: List<GitHubReleaseAsset> = emptyList()
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseAsset(
    @Json(name = "name") val name: String = "",
    @Json(name = "browser_download_url") val downloadUrl: String = ""
)

data class UpdateSettings(
    val githubRepo: String = "",
    val autoCheckEnabled: Boolean = true,
    val lastCheckedMillis: Long = 0L
)

data class AvailableUpdate(
    val currentVersion: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?
)

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Checking : UpdateCheckResult()
    data object NotConfigured : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class UpdateFound(val update: AvailableUpdate) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Google Play policy-compliant update checker.
 *
 * Queries the public GitHub Releases API for a user-configured repository (`owner/repo`) and
 * compares semantic versions against `BuildConfig.VERSION_NAME`. Does NOT declare
 * `REQUEST_INSTALL_PACKAGES` and does NOT download or execute APK binaries directly; users
 * open the verified HTTPS GitHub Release link via `Intent.ACTION_VIEW`.
 */
class AppUpdateChecker(context: Context) {

    private val appContext = context.applicationContext
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val adapter = moshi.adapter(GitHubReleaseResponse::class.java)

    private val repoKey = stringPreferencesKey("github_repo")
    private val autoCheckKey = booleanPreferencesKey("auto_check_updates")
    private val lastCheckedKey = longPreferencesKey("last_checked_millis")

    val settings: Flow<UpdateSettings> = appContext.updatePrefsDataStore.data.map { prefs ->
        UpdateSettings(
            githubRepo = prefs[repoKey].orEmpty(),
            autoCheckEnabled = prefs[autoCheckKey] ?: true,
            lastCheckedMillis = prefs[lastCheckedKey] ?: 0L
        )
    }

    suspend fun saveSettings(rawRepo: String, autoCheckEnabled: Boolean): Result<String> {
        val cleaned = normalizeRepoInput(rawRepo)
        if (cleaned.isNotEmpty() && !REPO_REGEX.matches(cleaned)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid GitHub repo like username/bussid-music")
            )
        }
        appContext.updatePrefsDataStore.edit { prefs ->
            prefs[repoKey] = cleaned
            prefs[autoCheckKey] = autoCheckEnabled
        }
        return Result.success(cleaned)
    }

    suspend fun checkLatestRelease(
        repo: String,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanedRepo = normalizeRepoInput(repo)
        if (cleanedRepo.isBlank()) return@withContext UpdateCheckResult.NotConfigured
        if (!REPO_REGEX.matches(cleanedRepo)) {
            return@withContext UpdateCheckResult.Error(
                "Invalid repository format. Use owner/repo (for example: username/bussid-music)."
            )
        }

        val apiUrl = URL("https://api.github.com/repos/$cleanedRepo/releases/latest")
        var connection: HttpURLConnection? = null
        try {
            connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BUSSID-Music-Updater")
            }

            val code = connection.responseCode
            appContext.updatePrefsDataStore.edit { prefs ->
                prefs[lastCheckedKey] = System.currentTimeMillis()
            }

            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val release = adapter.fromJson(body)
                        ?: return@withContext UpdateCheckResult.Error("Could not parse GitHub release response.")

                    val latestTag = release.tagName.trim()
                    if (latestTag.isBlank()) {
                        return@withContext UpdateCheckResult.UpToDate(currentVersionName)
                    }

                    val safeReleaseUrl = sanitizeGitHubHttpsUrl(release.htmlUrl)
                        ?: "https://github.com/$cleanedRepo/releases"
                    val safeApkUrl = release.assets
                        .firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                        ?.downloadUrl
                        ?.let(::sanitizeGitHubHttpsUrl)

                    if (isNewerVersion(latestTag, currentVersionName)) {
                        UpdateCheckResult.UpdateFound(
                            AvailableUpdate(
                                currentVersion = currentVersionName,
                                latestVersion = latestTag.removePrefix("v").removePrefix("V"),
                                releaseTitle = release.name?.takeIf { it.isNotBlank() } ?: latestTag,
                                releaseNotes = release.body?.trim().orEmpty(),
                                releasePageUrl = safeReleaseUrl,
                                apkDownloadUrl = safeApkUrl
                            )
                        )
                    } else {
                        UpdateCheckResult.UpToDate(currentVersionName)
                    }
                }

                HttpURLConnection.HTTP_NOT_FOUND ->
                    UpdateCheckResult.Error("No published GitHub Releases found for $cleanedRepo yet.")

                else ->
                    UpdateCheckResult.Error("Update check failed (HTTP $code). Try again later.")
            }
        } catch (t: Throwable) {
            UpdateCheckResult.Error(t.message ?: "Unable to reach GitHub Releases.")
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private val REPO_REGEX = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")
        private val ALLOWED_HOSTS = setOf(
            "github.com",
            "www.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com"
        )

        /**
         * Accepts either `owner/repo` or a full `https://github.com/owner/repo` URL.
         */
        fun normalizeRepoInput(input: String): String {
            var trimmed = input.trim().trimEnd('/')
            trimmed = trimmed
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .removeSuffix(".git")
            return trimmed
        }

        /**
         * Validates that outbound links strictly use HTTPS on trusted GitHub hosts.
         */
        fun sanitizeGitHubHttpsUrl(rawUrl: String): String? {
            return runCatching {
                val url = URL(rawUrl.trim())
                if (url.protocol.equals("https", ignoreCase = true) &&
                    url.host.lowercase() in ALLOWED_HOSTS
                ) {
                    url.toString()
                } else {
                    null
                }
            }.getOrNull()
        }

        /**
         * Compares dotted semantic version strings (e.g., `v1.2.0` vs `1.0`).
         */
        fun isNewerVersion(candidateRaw: String, currentRaw: String): Boolean {
            val candidateParts = parseVersionParts(candidateRaw)
            val currentParts = parseVersionParts(currentRaw)
            if (candidateParts.isEmpty()) return false
            val maxLen = maxOf(candidateParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val c = candidateParts.getOrElse(i) { 0 }
                val cur = currentParts.getOrElse(i) { 0 }
                if (c != cur) return c > cur
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int> {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            return cleaned.split('.')
                .mapNotNull { it.trim().toIntOrNull() }
        }
    }
}

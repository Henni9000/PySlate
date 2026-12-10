package com.example.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val version: AppVersion,
    val rawTag: String,
    val releaseName: String,
    val changelog: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val isPreRelease: Boolean,
    val publishedAt: String
)

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class UpToDate(val currentVersion: AppVersion, val latestSeen: AppReleaseInfo?) : UpdateCheckResult
    data class UpdateAvailable(val currentVersion: AppVersion, val release: AppReleaseInfo) : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

interface UpdateCheckService {
    suspend fun checkForUpdates(
        repoSlug: String,
        currentVersion: AppVersion,
        includePreReleases: Boolean
    ): UpdateCheckResult
}

class GitHubUpdateChecker(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) : UpdateCheckService {

    override suspend fun checkForUpdates(
        repoSlug: String,
        currentVersion: AppVersion,
        includePreReleases: Boolean
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repoSlug.trim()
        if (!REPO_SLUG_REGEX.matches(cleanRepo)) {
            return@withContext UpdateCheckResult.Failed(
                "Invalid repository format '$cleanRepo'. Expected owner/repo."
            )
        }

        val url = "https://api.github.com/repos/$cleanRepo/releases?per_page=10"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PySlate-Android/${currentVersion.formatted}")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val body = response.body?.string().orEmpty()
                        evaluateReleasesPayload(
                            jsonPayload = body,
                            currentVersion = currentVersion,
                            includePreReleases = includePreReleases
                        )
                    }
                    404 -> UpdateCheckResult.Failed(
                        "No published releases found for $cleanRepo yet (current: ${currentVersion.formattedTag})."
                    )
                    403 -> UpdateCheckResult.Failed(
                        "GitHub API rate limit reached. Try again in a few minutes."
                    )
                    else -> UpdateCheckResult.Failed(
                        "Update server returned HTTP ${response.code}."
                    )
                }
            }
        }.getOrElse { err ->
            UpdateCheckResult.Failed(
                "Could not reach update server: ${err.localizedMessage ?: "network error"}"
            )
        }
    }

    companion object {
        val REPO_SLUG_REGEX = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")
        private val VERSION_CODE_HINT_REGEX = Regex("""(?i)version[_\s-]*code\s*[:=]\s*(\d+)""")

        fun isValidRepoSlug(repoSlug: String): Boolean = REPO_SLUG_REGEX.matches(repoSlug.trim())

        fun sanitizeHttpsUrl(url: String?): String? {
            val trimmed = url?.trim() ?: return null
            return trimmed.takeIf { it.startsWith("https://", ignoreCase = true) }
        }

        fun evaluateReleasesPayload(
            jsonPayload: String,
            currentVersion: AppVersion,
            includePreReleases: Boolean
        ): UpdateCheckResult {
            val releases = parseReleasesJson(jsonPayload, includePreReleases)
            val best = releases.maxWithOrNull(compareBy { it.version })
                ?: return UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestSeen = null)

            return if (best.version.isNewerThan(currentVersion)) {
                UpdateCheckResult.UpdateAvailable(currentVersion = currentVersion, release = best)
            } else {
                UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestSeen = best)
            }
        }

        fun parseReleasesJson(
            jsonPayload: String,
            includePreReleases: Boolean
        ): List<AppReleaseInfo> {
            val trimmed = jsonPayload.trim()
            if (trimmed.isEmpty()) return emptyList()
            val array = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONArray().apply { put(JSONObject(trimmed)) }
            }

            val parsed = mutableListOf<AppReleaseInfo>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                val isPre = obj.optBoolean("prerelease", false)
                if (isPre && !includePreReleases) continue

                val rawTag = obj.optString("tag_name", "").trim()
                val releaseName = obj.optString("name", "").trim().ifBlank { rawTag }
                val bodyText = obj.optString("body", "").trim()
                val hintedCode = VERSION_CODE_HINT_REGEX.find(bodyText)?.groupValues?.get(1)?.toIntOrNull()
                val version = AppVersion.parseOrNull(rawTag, hintedCode)
                    ?: AppVersion.parseOrNull(releaseName, hintedCode)
                    ?: continue

                val htmlUrl = sanitizeHttpsUrl(obj.optString("html_url")) ?: continue
                val assets = obj.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (aIdx in 0 until assets.length()) {
                        val asset = assets.optJSONObject(aIdx) ?: continue
                        val assetName = asset.optString("name", "").lowercase()
                        val download = sanitizeHttpsUrl(asset.optString("browser_download_url"))
                        if (download != null && assetName.endsWith(".apk")) {
                            apkUrl = download
                            break
                        }
                    }
                }

                parsed.add(
                    AppReleaseInfo(
                        version = version,
                        rawTag = rawTag.ifBlank { version.formattedTag },
                        releaseName = releaseName.ifBlank { version.formattedTag },
                        changelog = bodyText,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        isPreRelease = isPre,
                        publishedAt = obj.optString("published_at", "").take(10)
                    )
                )
            }
            return parsed
        }
    }
}

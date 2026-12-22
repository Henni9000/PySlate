package de.henni9000.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val version: AppVersion,
    val rawTag: String,
    val releaseName: String,
    val changelog: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val isPreRelease: Boolean,
    val publishedAt: String,
    val updateNotice: String? = null,
    val noticeAssetUrl: String? = null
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
        .followSslRedirects(false)
        .build()
) : UpdateCheckService {

    override suspend fun checkForUpdates(
        repoSlug: String,
        currentVersion: AppVersion,
        includePreReleases: Boolean
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repoSlug.trim()
        if (!isValidRepoSlug(cleanRepo)) {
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
                        val body = readBodyBounded(response.body, MAX_RELEASES_JSON_BYTES).orEmpty()
                        val eval = evaluateReleasesPayload(
                            jsonPayload = body,
                            currentVersion = currentVersion,
                            includePreReleases = includePreReleases
                        )
                        if (eval is UpdateCheckResult.UpdateAvailable) {
                            val fetchedNotice = fetchUpdateNoticeForRelease(cleanRepo, eval.release)
                            if (!fetchedNotice.isNullOrBlank()) {
                                eval.copy(
                                    release = eval.release.copy(updateNotice = fetchedNotice)
                                )
                            } else {
                                eval
                            }
                        } else {
                            eval
                        }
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

    private fun fetchUpdateNoticeForRelease(repoSlug: String, release: AppReleaseInfo): String? {
        val candidateUrls = buildList {
            release.noticeAssetUrl?.let { add(it) }
            val safeTag = release.rawTag.trim()
            if (safeTag.matches(Regex("^[A-Za-z0-9._+-]+$")) && !safeTag.contains("..")) {
                add("https://raw.githubusercontent.com/$repoSlug/$safeTag/UPDATE_NOTICE.md")
            }
            add("https://raw.githubusercontent.com/$repoSlug/main/UPDATE_NOTICE.md")
        }.distinct()

        for (candidate in candidateUrls) {
            val safe = sanitizeHttpsUrl(candidate) ?: continue
            val text = runCatching {
                val req = Request.Builder()
                    .url(safe)
                    .header("User-Agent", "PySlate-Android/${release.version.formatted}")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) readBodyBounded(resp.body, MAX_NOTICE_BYTES) else null
                }
            }.getOrNull()
            val parsed = parseUpdateNotice(text.orEmpty(), release.version.normalizedEpoch)
            if (!parsed.isNullOrBlank()) return parsed
        }
        return release.updateNotice
    }

    companion object {
        val REPO_SLUG_REGEX = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")
        private val VERSION_CODE_HINT_REGEX = Regex("""(?i)version[_\s-]*code\s*[:=]\s*(\d+)""")
        private val NOTICE_MARKER_REGEX = Regex("""<!--\s*UPDATE_NOTICE_START\s*-->(.*?)<!--\s*UPDATE_NOTICE_END\s*-->""", RegexOption.DOT_MATCHES_ALL)

        private const val MAX_RELEASES_JSON_BYTES = 2 * 1024 * 1024
        private const val MAX_NOTICE_BYTES = 256 * 1024

        private fun readBodyBounded(body: okhttp3.ResponseBody?, maxBytes: Int): String? {
            body ?: return null
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) return null
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buf, 0, read)
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        fun isValidRepoSlug(repoSlug: String): Boolean {
            val trimmed = repoSlug.trim()
            if (!REPO_SLUG_REGEX.matches(trimmed)) return false
            val parts = trimmed.split('/')
            return parts.size == 2 && parts.none { it == "." || it == ".." }
        }

        fun sanitizeHttpsUrl(url: String?): String? {
            val trimmed = url?.trim() ?: return null
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
                return null
            }
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.rawUserInfo != null) return null
            val host = uri.host?.trim().orEmpty()
            if (host.isEmpty() || host.contains('@')) return null
            return uri.toASCIIString()
        }

        fun parseUpdateNotice(rawText: String, targetEpoch: String? = null): String? {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) return null
            val marked = NOTICE_MARKER_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()
            val candidate = marked?.ifBlank { trimmed } ?: trimmed
            if (!targetEpoch.isNullOrBlank()) {
                val epochHeadingRegex = Regex(
                    """(?im)^##\s+Epoch\s+`?_${Regex.escape(targetEpoch)}`?[^\r\n]*\r?\n(.*?)(?=^##\s+Epoch|\z)""",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
                )
                val match = epochHeadingRegex.find(candidate)
                if (match != null) {
                    val sectionBody = cleanNoticeMarkdown(match.groupValues[1])
                    if (sectionBody.isNotBlank()) return sectionBody
                }
            }
            val cleaned = cleanNoticeMarkdown(candidate)
            return cleaned.takeIf { it.isNotBlank() }
        }

        private fun cleanNoticeMarkdown(markdown: String): String {
            return markdown.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("<!--") && it != "---" }
                .joinToString("\n")
                .replace("**", "")
                .replace("`", "")
                .take(700)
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
                var noticeAssetUrl: String? = null
                if (assets != null) {
                    for (aIdx in 0 until assets.length()) {
                        val asset = assets.optJSONObject(aIdx) ?: continue
                        val assetName = asset.optString("name", "").lowercase()
                        val download = sanitizeHttpsUrl(asset.optString("browser_download_url"))
                        if (download != null && assetName.endsWith(".apk") && apkUrl == null) {
                            apkUrl = download
                        } else if (download != null && assetName in setOf("update_notice.md", "update_notice.txt", "update-notice.md")) {
                            noticeAssetUrl = download
                        }
                    }
                }

                val inlineNotice = parseUpdateNotice(bodyText, version.normalizedEpoch)
                    ?.takeIf { NOTICE_MARKER_REGEX.containsMatchIn(bodyText) || bodyText.contains("Manual Reinstall", ignoreCase = true) }

                parsed.add(
                    AppReleaseInfo(
                        version = version,
                        rawTag = rawTag.ifBlank { version.formattedTag },
                        releaseName = releaseName.ifBlank { version.formattedTag },
                        changelog = bodyText,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        isPreRelease = isPre,
                        publishedAt = obj.optString("published_at", "").take(10),
                        updateNotice = inlineNotice,
                        noticeAssetUrl = noticeAssetUrl
                    )
                )
            }
            return parsed
        }
    }
}

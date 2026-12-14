package de.henni9000.update

/**
 * Semantic version representation supporting pre-1.0.0 development versions (0.x.y),
 * optional breaking security/structure epoch letters (_a, _b, ...),
 * optional pre-release tags (-alpha.1, -beta, -rc.1), and optional Android build codes.
 */
data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
    val versionCode: Int? = null,
    val epoch: String? = null
) : Comparable<AppVersion> {

    val isPreOneZero: Boolean get() = major == 0

    val normalizedEpoch: String?
        get() = epoch?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    val formatted: String
        get() = buildString {
            append(major).append('.').append(minor).append('.').append(patch)
            val ep = normalizedEpoch
            if (ep != null) {
                append('_').append(ep)
            }
            if (!preRelease.isNullOrBlank()) {
                append('-').append(preRelease)
            }
        }

    val formattedTag: String get() = "v$formatted"

    /**
     * Returns true when this version introduces a breaking security, signing-key,
     * or structural epoch letter (e.g. `_a`, `_b`) that differs from [current].
     * Cross-epoch updates cannot be installed in-place and must be saved to Downloads
     * for a clean manual reinstall.
     */
    fun requiresManualReinstallFrom(current: AppVersion): Boolean {
        val targetEpoch = normalizedEpoch ?: return false
        return targetEpoch != current.normalizedEpoch
    }

    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val epochCmp = compareEpochs(normalizedEpoch, other.normalizedEpoch)
        if (epochCmp != 0) return epochCmp

        val aPre = preRelease?.takeIf { it.isNotBlank() }
        val bPre = other.preRelease?.takeIf { it.isNotBlank() }
        if (aPre == null && bPre != null) return 1 // 0.2.0 > 0.2.0-beta.1
        if (aPre != null && bPre == null) return -1
        if (aPre != null && bPre != null) {
            val aParts = aPre.split('.')
            val bParts = bPre.split('.')
            val count = minOf(aParts.size, bParts.size)
            for (i in 0 until count) {
                val pA = aParts[i]
                val pB = bParts[i]
                val nA = pA.toIntOrNull()
                val nB = pB.toIntOrNull()
                val cmp = when {
                    nA != null && nB != null -> nA.compareTo(nB)
                    nA != null -> -1 // numeric identifiers have lower precedence per SemVer 2.0.0
                    nB != null -> 1
                    else -> pA.compareTo(pB)
                }
                if (cmp != 0) return cmp
            }
            if (aParts.size != bParts.size) return aParts.size.compareTo(bParts.size)
        }
        return 0
    }

    fun isNewerThan(current: AppVersion): Boolean {
        val epochCmp = compareEpochs(normalizedEpoch, current.normalizedEpoch)
        if (epochCmp > 0) return true
        if (epochCmp < 0) return false
        val semverCmp = this.compareTo(current)
        if (semverCmp != 0) return semverCmp > 0
        val remoteCode = this.versionCode
        val localCode = current.versionCode
        return remoteCode != null && localCode != null && remoteCode > localCode
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:_([A-Za-z]+))?(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$"""
        )

        internal fun compareEpochs(a: String?, b: String?): Int {
            val normA = a?.lowercase()?.takeIf { it.isNotBlank() }
            val normB = b?.lowercase()?.takeIf { it.isNotBlank() }
            if (normA == null && normB == null) return 0
            if (normA == null) return -1
            if (normB == null) return 1
            if (normA.length != normB.length) return normA.length.compareTo(normB.length)
            return normA.compareTo(normB)
        }

        fun parseOrNull(raw: String, versionCode: Int? = null): AppVersion? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            val epoch = match.groupValues[4].takeIf { it.isNotBlank() }?.lowercase()
            val pre = match.groupValues[5].takeIf { it.isNotBlank() }
            val buildMeta = match.groupValues[6].takeIf { it.isNotBlank() }
            val parsedCode = versionCode ?: buildMeta?.let { meta ->
                Regex("""\d+""").find(meta)?.value?.toIntOrNull()
            }
            return AppVersion(
                major = major,
                minor = minor,
                patch = patch,
                preRelease = pre,
                versionCode = parsedCode,
                epoch = epoch
            )
        }

        fun parseOrDefault(
            raw: String,
            versionCode: Int? = null,
            fallback: AppVersion = AppVersion(0, 6, 0, versionCode = versionCode, epoch = "a")
        ): AppVersion = parseOrNull(raw, versionCode) ?: fallback
    }
}

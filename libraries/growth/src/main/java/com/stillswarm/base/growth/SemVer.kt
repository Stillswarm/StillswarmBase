package com.stillswarm.base.growth

/**
 * Comparable semantic version (`MAJOR.MINOR.PATCH`).
 *
 * Use [parseStrictOrNull] when validating Remote Config values and [parseInstalledOrNull] when
 * reading an app's installed `versionName` (which may omit the patch segment or carry local
 * `-prerelease` / `+build` suffixes).
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<SemVer> {
    init {
        require(major >= 0) { "major must be non-negative" }
        require(minor >= 0) { "minor must be non-negative" }
        require(patch >= 0) { "patch must be non-negative" }
    }

    override fun compareTo(other: SemVer): Int {
        val majorCmp = major.compareTo(other.major)
        if (majorCmp != 0) return majorCmp
        val minorCmp = minor.compareTo(other.minor)
        if (minorCmp != 0) return minorCmp
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val STRICT_PATTERN = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$")
        private val INSTALLED_PATTERN = Regex("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:[-+].*)?$")

        /** Parses canonical `MAJOR.MINOR.PATCH` strictly (for Remote Config validators). */
        fun parseStrictOrNull(raw: String): SemVer? {
            val match = STRICT_PATTERN.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            return SemVer(
                major = major,
                minor = minor,
                patch = patch,
            )
        }

        /**
         * Parses an installed `versionName`. Supports `MAJOR.MINOR` (defaulting patch to `0`) and
         * ignores trailing `-prerelease` / `+build` suffixes so local debug builds parse cleanly.
         */
        fun parseInstalledOrNull(raw: String): SemVer? {
            val match = INSTALLED_PATTERN.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patchRaw = match.groupValues[3]
            val patch = if (patchRaw.isEmpty()) 0 else (patchRaw.toIntOrNull() ?: return null)
            return SemVer(
                major = major,
                minor = minor,
                patch = patch,
            )
        }
    }
}

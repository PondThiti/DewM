package com.stardewhub.app.core.common

/**
 * Lightweight semantic version parser supporting Stardew Valley & SMAPI versions
 * such as "1.6.15.3", "4.3.2-beta.1", "v2.4.0".
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val build: Int = 0,
    val preRelease: String? = null
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (build != other.build) return build.compareTo(other.build)
        return when {
            preRelease == null && other.preRelease == null -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            else -> preRelease.compareTo(other.preRelease, ignoreCase = true)
        }
    }

    override fun toString(): String {
        val core = if (build > 0) "$major.$minor.$patch.$build" else "$major.$minor.$patch"
        return if (preRelease.isNullOrBlank()) core else "$core-$preRelease"
    }

    companion object {
        private val VERSION_REGEX = Regex("""^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:\.(\d+))?(?:[-+](.+))?$""")

        fun parseOrNull(raw: String?): SemVer? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim().substringBefore(' ')
            val match = VERSION_REGEX.matchEntire(cleaned) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: 0
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            val build = match.groupValues[4].toIntOrNull() ?: 0
            val pre = match.groupValues[5].takeIf { it.isNotBlank() }
            return SemVer(major, minor, patch, build, pre)
        }
    }
}

package com.materialmate.app.data.update

/**
 * Semantic comparison for MaterialMate's dotted numeric versions (`5.6`, `5.10.1`).
 * A leading `v` and leading zeroes are accepted; suffixes and non-numeric tags are rejected.
 */
object UpdateVersion {
    private val versionPattern = Regex("^[vV]?(\\d+(?:\\.\\d+){1,3})$")

    /** Returns a canonical version (`v5.07` -> `5.7`) or null when the text is not a version. */
    fun normalize(raw: String): String? {
        val match = versionPattern.matchEntire(raw.trim()) ?: return null
        val parts = match.groupValues[1].split('.')
        if (parts.any { it.length > 9 }) return null
        return parts.joinToString(".") { part -> part.toInt().toString() }
    }

    /** Positive when [left] is newer, negative when older, zero when equal, null when invalid. */
    fun compare(left: String, right: String): Int? {
        val leftParts = normalize(left)?.split('.')?.map(String::toInt) ?: return null
        val rightParts = normalize(right)?.split('.')?.map(String::toInt) ?: return null
        val size = maxOf(leftParts.size, rightParts.size)
        for (index in 0 until size) {
            val difference = leftParts.getOrElse(index) { 0 }.compareTo(rightParts.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean = (compare(candidate, current) ?: 0) > 0

    fun sameVersion(left: String, right: String): Boolean = compare(left, right) == 0
}

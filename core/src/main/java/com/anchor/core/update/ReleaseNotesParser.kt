// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.update

/**
 * Extracts version-specific changelog notes from Markdown files (`CHANGELOG.md`),
 * keeping release notes free of hardcoded version text.
 */
object ReleaseNotesParser {

    private val HEADING_VERSION_REGEX = Regex("""^(#{1,3})\s+.*?\bv?(\d+\.\d+(?:\.\d+)?)\b.*$""")
    private val ANY_SECTION_HEADING = Regex("""^(#{1,2})\s+.*$""")

    /**
     * Finds the section matching [versionName] (e.g. "1.2.0" or "v1.2.0") in [changelogMarkdown]
     * and returns its trimmed markdown body up to the next section heading.
     */
    fun extractVersionSection(
        changelogMarkdown: String,
        versionName: String,
        maxChars: Int = 6_000,
    ): String? {
        val target = normalizeVersion(versionName) ?: return null
        val lines = changelogMarkdown.replace("\r\n", "\n").lines()
        var captureLevel = -1
        val out = ArrayList<String>()

        for (raw in lines) {
            if (captureLevel < 0) {
                val m = HEADING_VERSION_REGEX.matchEntire(raw.trim()) ?: continue
                val headingVer = normalizeVersion(m.groupValues[2])
                if (headingVer == target) {
                    captureLevel = m.groupValues[1].length
                }
            } else {
                val h = ANY_SECTION_HEADING.matchEntire(raw.trim())
                if (h != null && h.groupValues[1].length <= captureLevel) {
                    break
                }
                out.add(raw)
            }
        }

        if (captureLevel < 0) return null
        val body = out.joinToString("\n").trim()
        return body.takeIf { it.isNotEmpty() }?.take(maxChars)
    }

    private fun normalizeVersion(v: String): String? {
        val m = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""").find(v.trim()) ?: return null
        val major = m.groupValues[1].toInt()
        val minor = m.groupValues[2].toInt()
        val patch = m.groupValues[3].toIntOrNull() ?: 0
        return "$major.$minor.$patch"
    }
}

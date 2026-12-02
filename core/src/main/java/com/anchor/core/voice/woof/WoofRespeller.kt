// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice.woof

import java.text.Normalizer

/**
 * Rewrites hard names into English-letter respellings from Woof's `respell.tsv`
 * (written form ⇥ respelling ⇥ optional flags; `#` comments).
 *
 * Matching is whole-word, case- and accent-insensitive, longest entry first (entries may span
 * several words). A trailing `'s` is kept. Entries flagged `c` (names made of ordinary words)
 * only match when every source word is capitalised. Inside a hyphenated word, a part matches
 * alone only when it is capitalised and the rest is lowercase ("Kafka-esque"). The replacement
 * gets a capital first letter when the source had one.
 */
class WoofRespeller private constructor(
    private val entries: Map<String, Pair<String, Boolean>>,
    private val maxWords: Int,
) {
    val size: Int get() = entries.size

    fun apply(text: String): String {
        if (entries.isEmpty()) return text
        val tokens = TOKEN.findAll(text).toList()
        if (tokens.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        var i = 0
        while (i < tokens.size) {
            val hit = longestAt(text, tokens, i)
            if (hit != null) {
                val (n, repl, possessive) = hit
                val first = tokens[i]
                val end = tokens[i + n - 1]
                sb.append(text, last, first.range.first)
                sb.append(caseLike(first.value, repl)).append(possessive)
                last = end.range.last + 1
                i += n
                continue
            }
            // A part of a hyphenated word: only "Capital-lowercase" forms.
            val w = tokens[i].value
            if ('-' in w) {
                val parts = w.split('-')
                val start = tokens[i].range.first
                var off = 0
                val rebuilt = StringBuilder()
                var changed = false
                for ((pi, p) in parts.withIndex()) {
                    val othersLower = parts.withIndex().all { (j, q) -> j == pi || q.isEmpty() || q.first().isLowerCase() }
                    val e = if (p.isNotEmpty() && p.first().isUpperCase() && othersLower) entries[key(p)] else null
                    if (e != null && (!e.second || p.first().isUpperCase())) { rebuilt.append(caseLike(p, e.first)); changed = true } else rebuilt.append(p)
                    if (pi < parts.lastIndex) rebuilt.append('-')
                    off += p.length + 1
                }
                if (changed) {
                    sb.append(text, last, start).append(rebuilt)
                    last = tokens[i].range.last + 1
                }
            }
            i++
        }
        sb.append(text, last, text.length)
        return sb.toString()
    }

    private data class Hit(val words: Int, val replacement: String, val possessive: String)

    private fun longestAt(text: String, tokens: List<MatchResult>, i: Int): Hit? {
        for (n in minOf(maxWords, tokens.size - i) downTo 1) {
            // Words must be separated by plain spaces (or a hyphen inside a token).
            if (n > 1) {
                var ok = true
                for (j in i until i + n - 1) {
                    val gap = text.substring(tokens[j].range.last + 1, tokens[j + 1].range.first)
                    if (gap != " ") { ok = false; break }
                }
                if (!ok) continue
            }
            val words = (i until i + n).map { tokens[it].value }
            var possessive = ""
            val lastWord = words.last()
            val keyWords = words.toMutableList()
            if (lastWord.length > 2 && (lastWord.endsWith("'s") || lastWord.endsWith("’s"))) {
                possessive = lastWord.takeLast(2).replace('’', '\'')
                keyWords[keyWords.lastIndex] = lastWord.dropLast(2)
            }
            if (n == 1 && '-' in keyWords[0] && entries[key(keyWords[0])] == null) continue
            val e = entries[key(keyWords.joinToString(" "))] ?: continue
            if (e.second && !keyWords.all { w -> w.split('-').all { it.isNotEmpty() && it.first().isUpperCase() } }) continue
            return Hit(n, e.first, possessive)
        }
        return null
    }

    companion object {
        private val TOKEN = Regex("""[\p{L}\p{M}][\p{L}\p{M}'’\-]*[\p{L}\p{M}]|[\p{L}\p{M}]""")
        val EMPTY = WoofRespeller(emptyMap(), 1)

        fun key(s: String): String {
            val noAccents = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
            return noAccents.lowercase().replace('’', '\'').replace('-', ' ').replace(Regex("""\s+"""), " ").trim()
        }

        private fun caseLike(source: String, repl: String): String =
            if (source.firstOrNull()?.isUpperCase() == true && repl.firstOrNull()?.isLowerCase() == true) repl.replaceFirstChar { it.uppercase() } else repl

        /** Parses the lexicon; bad lines are skipped, never fatal. */
        fun parse(tsv: String): WoofRespeller {
            val map = HashMap<String, Pair<String, Boolean>>()
            var maxWords = 1
            for (raw in tsv.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.trimStart().startsWith("#")) continue
                val cols = line.split('\t')
                if (cols.size < 2) continue
                val k = key(cols[0])
                val v = cols[1].trim()
                if (k.isEmpty() || v.isEmpty()) continue
                val c = cols.getOrNull(2)?.contains('c') == true
                map.putIfAbsent(k, v to c)
                maxWords = maxOf(maxWords, k.count { it == ' ' } + 1)
            }
            return WoofRespeller(map, maxWords.coerceAtMost(6))
        }
    }
}

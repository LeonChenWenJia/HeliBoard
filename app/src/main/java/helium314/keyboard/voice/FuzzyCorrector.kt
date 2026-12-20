// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

/**
 * Deterministic correction of a transcript against a hotword list (user dictionary, contacts, voice-only words):
 * exact (case-insensitive) matches get the hotword's casing, 1-edit matches are replaced,
 * 2-edit matches are only offered as [Suggestion]s.
 */
class FuzzyCorrector(hotwords: Collection<String>, private val minLength: Int = 4) {
    data class Suggestion(val heard: String, val candidate: String)
    data class Result(val text: String, val suggestions: List<Suggestion>)

    private val all = hotwords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    private val words = all.filter { ' ' !in it }
    private val byLower = words.associateBy { it.lowercase() }
    // multi-word hotwords as token lists, longest first
    private val phrases = all.filter { ' ' in it }.map { it to TOKEN.findAll(it).map { m -> m.value }.toList() }
        .filter { it.second.size > 1 }.sortedByDescending { it.second.size }

    fun correct(text: String): Result {
        if (all.isEmpty()) return Result(text, emptyList())
        val suggestions = ArrayList<Suggestion>()
        val tokens = TOKEN.findAll(text).toList()
        val sb = StringBuilder()
        var pos = 0
        var i = 0
        while (i < tokens.size) {
            val m = tokens[i]
            val phrase = matchPhrase(text, tokens, i)
            sb.append(text, pos, m.range.first)
            if (phrase != null) {
                sb.append(phrase.first)
                i += phrase.second
                pos = tokens[i - 1].range.last + 1
                continue
            }
            sb.append(correctWord(m.value, suggestions))
            pos = m.range.last + 1
            i++
        }
        sb.append(text, pos, text.length)
        return Result(sb.toString(), suggestions)
    }

    /** Multi-word hotword at token [i] (words separated by whitespace only): exact or 1 edit away. Returns it and its token count. */
    private fun matchPhrase(text: String, tokens: List<MatchResult>, i: Int): Pair<String, Int>? {
        for ((phrase, parts) in phrases) {
            val n = parts.size
            if (i + n > tokens.size) continue
            if ((i until i + n - 1).any { text.substring(tokens[it].range.last + 1, tokens[it + 1].range.first).isNotBlank() }) continue
            val heard = (i until i + n).joinToString(" ") { tokens[it].value.lowercase() }
            val want = parts.joinToString(" ").lowercase()
            if (heard == want || (want.length >= minLength + 2 && heard[0] == want[0] && editDistance(heard, want, 1) <= 1)) return phrase to n
        }
        return null
    }

    private fun correctWord(token: String, suggestions: MutableList<Suggestion>): String {
        val lower = token.lowercase()
        byLower[lower]?.let { return it }
        if (lower.length < minLength) return token
        var best: String? = null
        var bestDist = 3
        for (w in words) {
            if (w.length < minLength || kotlin.math.abs(w.length - lower.length) > 2) continue
            if (w.lowercase()[0] != lower[0]) continue
            val d = editDistance(lower, w.lowercase(), bestDist - 1)
            if (d < bestDist) { bestDist = d; best = w }
        }
        return when {
            best == null -> token
            bestDist == 1 -> best
            else -> { suggestions.add(Suggestion(token, best)); token }
        }
    }

    companion object {
        private val TOKEN = Regex("[\\p{L}'’]+")

        /** Levenshtein distance; returns a value > [max] as soon as it is known to exceed it. */
        fun editDistance(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
            if (kotlin.math.abs(a.length - b.length) > max) return max + 1
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                var rowMin = cur[0]
                for (j in 1..b.length) {
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                    rowMin = minOf(rowMin, cur[j])
                }
                if (rowMin > max) return max + 1
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }
    }
}

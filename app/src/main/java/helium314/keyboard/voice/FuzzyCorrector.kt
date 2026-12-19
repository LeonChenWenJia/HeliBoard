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

    private val words = hotwords.map { it.trim() }.filter { it.isNotEmpty() && ' ' !in it }.distinct()
    private val byLower = words.associateBy { it.lowercase() }

    fun correct(text: String): Result {
        if (words.isEmpty()) return Result(text, emptyList())
        val suggestions = ArrayList<Suggestion>()
        val corrected = TOKEN.replace(text) { m ->
            val token = m.value
            val lower = token.lowercase()
            byLower[lower]?.let { return@replace it }
            if (lower.length < minLength) return@replace token
            var best: String? = null
            var bestDist = 3
            for (w in words) {
                if (w.length < minLength || kotlin.math.abs(w.length - lower.length) > 2) continue
                if (w.lowercase()[0] != lower[0]) continue
                val d = editDistance(lower, w.lowercase(), bestDist - 1)
                if (d < bestDist) { bestDist = d; best = w }
            }
            when {
                best == null -> token
                bestDist == 1 -> best
                else -> { suggestions.add(Suggestion(token, best)); token }
            }
        }
        return Result(corrected, suggestions)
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

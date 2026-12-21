// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

/**
 * Rules-only cleanup: lowercases all-caps ASR output, removes filler words, fixes "i", capitalizes sentence
 * starts and (optionally) adds a final period. Deterministic and free, also used as fallback for LLM/cloud backends.
 */
class RulesPostProcessor(private val addFinalPeriod: Boolean = false) : TranscriptPostProcessor {
    override fun process(text: String, textBeforeCursor: CharSequence): String {
        var t = text.trim()
        if (t.isEmpty()) return t
        // models like the zipformer output ALL CAPS
        if (t.any { it.isLetter() } && t == t.uppercase()) t = t.lowercase()
        t = FILLERS.replace(t, " ")
        t = t.replace(Regex("\\s+"), " ").trim()
        t = CurrencyRules.format(t)
        t = t.replace(Regex("\\bi\\b"), "I")
        // capitalize after sentence ends within the text
        t = Regex("([.!?]\\s+)([a-z])").replace(t) { it.groupValues[1] + it.groupValues[2].uppercase() }
        val before = textBeforeCursor.trimEnd()
        val sentenceStart = before.isEmpty() || before.last() in ".!?" || textBeforeCursor.endsWith("\n") ||
            LIST_MARKER.containsMatchIn(textBeforeCursor)
        if (sentenceStart) t = t.replaceFirstChar { it.uppercaseChar() }
        if (addFinalPeriod && t.last().isLetterOrDigit()) t += "."
        return t
    }

    companion object {
        private val LIST_MARKER = Regex("(^|\\n)(\\d+\\.|-) $")
        private val FILLERS = Regex("\\b(um+|uh+|erm|er|hmm+)\\b[,.]?", RegexOption.IGNORE_CASE)
    }
}

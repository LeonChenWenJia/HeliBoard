// SPDX-License-Identifier: GPL-3.0-only
// Spoken punctuation and command vocabulary modelled on talonhub/community (MIT, https://github.com/talonhub/community),
// reduced to the subset useful for dictating on a phone keyboard.
package helium314.keyboard.voice

/** Table driven [CommandGrammar]. Holds the numbered-list counter of the session; use [reset] when a new session starts. */
class TalonGrammar : CommandGrammar {
    private var listNumber = 0

    fun reset() { listNumber = 0 }

    override fun parse(text: String): List<VoiceAction> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ArrayList<VoiceAction>()
        val pending = ArrayList<String>()
        fun flush() {
            if (pending.isNotEmpty()) out.add(VoiceAction.Text(pending.joinToString(" ")))
            pending.clear()
        }
        var i = 0
        while (i < words.size) {
            val match = (MAX_PHRASE downTo 1).firstNotNullOfOrNull { n ->
                if (i + n > words.size) return@firstNotNullOfOrNull null
                val phrase = words.subList(i, i + n).joinToString(" ") { it.lowercase().trim(',', '.', '?', '!') }
                COMMANDS[phrase]?.let { n to it }
            }
            if (match == null) { pending.add(words[i]); i++; continue }
            flush()
            out.add(match.second(this))
            i += match.first
        }
        flush()
        return out
    }

    private fun nextNumber(restart: Boolean): VoiceAction {
        listNumber = if (restart) 1 else listNumber + 1
        return VoiceAction.Literal("\n$listNumber. ")
    }

    companion object {
        private val SPOKEN: Map<String, String> = mapOf(
            "comma" to ",", "period" to ".", "full stop" to ".", "dot" to ".", "question mark" to "?",
            "exclamation mark" to "!", "exclamation point" to "!", "colon" to ":", "semicolon" to ";",
            "new line" to "\n", "newline" to "\n", "new paragraph" to "\n\n",
            "bullet" to "\n- ", "new bullet" to "\n- ", "bullet point" to "\n- ",
            "open paren" to "(", "close paren" to ")",
        )
        private val COMMANDS: Map<String, (TalonGrammar) -> VoiceAction> = buildMap {
            SPOKEN.forEach { (k, v) -> put(k) { VoiceAction.Literal(v) } }
            for (k in listOf("scratch that", "undo that")) put(k) { VoiceAction.Undo }
            for (k in listOf("delete last word", "delete word")) put(k) { VoiceAction.DeleteLastWord }
            for (k in listOf("go to start", "go to the start", "go to beginning")) put(k) { VoiceAction.GoToStart }
            for (k in listOf("go to end", "go to the end")) put(k) { VoiceAction.GoToEnd }
            put("make that a numbered list") { VoiceAction.MakeList(true) }
            put("make that a bullet list") { VoiceAction.MakeList(false) }
            put("start numbered list") { it.nextNumber(true) }
            put("next number") { it.nextNumber(false) }
        }
        private val MAX_PHRASE = COMMANDS.keys.maxOf { it.count { c -> c == ' ' } + 1 }
    }
}

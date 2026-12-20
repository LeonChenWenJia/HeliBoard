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
        var numbered = false
        var i = 0
        while (i < words.size) {
            val w = words[i].lowercase().trim(',', '.', '?', '!')
            // "capitalize hello" / "all caps hello": the next word is committed as is
            val caps = if (w == "capitalize") 1 else if (w == "all" && words.getOrNull(i + 1)?.lowercase() == "caps") 2 else 0
            if (caps > 0 && i + caps < words.size) {
                val target = words[i + caps].trim(',', '.', '?', '!')
                flush()
                out.add(VoiceAction.Literal(if (caps == 1) target.lowercase().replaceFirstChar { it.uppercaseChar() } else target.uppercase(), attachLeft = false))
                i += caps + 1
                continue
            }
            // "one is ...", "two is ...": numbered list items
            val n = NUMBER_WORDS[w]
            if (n != null && words.getOrNull(i + 1)?.lowercase() == "is" && (n == 1 || n == listNumber + 1)) {
                if (pending.isNotEmpty()) pending[pending.lastIndex] = pending.last().trimEnd('.', ',', ';')
                flush()
                listNumber = n
                numbered = true
                out.add(VoiceAction.ListItem("$n. "))
                i += 2
                continue
            }
            val match = (MAX_PHRASE downTo 1).firstNotNullOfOrNull { n ->
                if (i + n > words.size) return@firstNotNullOfOrNull null
                val phrase = words.subList(i, i + n).joinToString(" ") { it.lowercase().trim(',', '.', '?', '!') }
                COMMANDS[phrase]?.let { n to it }
            }
            if (match == null) { pending.add(if (numbered) NUMBER_WORDS[w]?.toString() ?: words[i] else words[i]); i++; continue }
            flush()
            val action = match.second(this)
            if (action is VoiceAction.ListItem && action.marker[0].isDigit()) numbered = true
            out.add(action)
            i += match.first
        }
        flush()
        return out
    }

    private fun nextNumber(restart: Boolean): VoiceAction {
        listNumber = if (restart) 1 else listNumber + 1
        return VoiceAction.ListItem("$listNumber. ")
    }

    companion object {
        private val SPOKEN: Map<String, String> = mapOf(
            "comma" to ",", "period" to ".", "full stop" to ".", "dot" to ".", "question mark" to "?",
            "exclamation mark" to "!", "exclamation point" to "!", "colon" to ":", "semicolon" to ";",
            "new line" to "\n", "newline" to "\n", "new paragraph" to "\n\n",
            "ellipsis" to "...", "asterisk" to "*", "percent sign" to "%",
            "open paren" to "(", "close paren" to ")",
        )
        private val NUMBER_WORDS: Map<String, Int> = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty").withIndex().associate { it.value to it.index }
        private val COMMANDS: Map<String, (TalonGrammar) -> VoiceAction> = buildMap {
            SPOKEN.forEach { (k, v) -> put(k) { VoiceAction.Literal(v) } }
            // attached on both sides: "well-known", "and/or", "user@example"
            for ((k, v) in listOf("hyphen" to "-", "slash" to "/", "at sign" to "@")) put(k) { VoiceAction.Literal(v, attachRight = true) }
            put("dash") { VoiceAction.Literal(" \u2014 ") }
            put("ampersand") { VoiceAction.Literal("&", attachLeft = false) }
            put("hashtag") { VoiceAction.Literal("#", attachLeft = false, attachRight = true) }
            put("open quote") { VoiceAction.Literal("\"", attachLeft = false, attachRight = true) }
            put("close quote") { VoiceAction.Literal("\"") }
            put("open bracket") { VoiceAction.Literal("[", attachLeft = false, attachRight = true) }
            put("close bracket") { VoiceAction.Literal("]") }
            for (k in listOf("bullet", "new bullet", "bullet point")) put(k) { VoiceAction.ListItem("- ") }
            put("indent") { VoiceAction.Indent }
            put("unindent") { VoiceAction.Unindent }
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

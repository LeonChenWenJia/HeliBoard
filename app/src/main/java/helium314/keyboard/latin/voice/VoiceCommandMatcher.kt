// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

/** What a voice utterance means. */
sealed interface VoiceCommand {
    /** discard the text dictated in this voice session */
    data object Clear : VoiceCommand
    /** wipe the whole text field */
    data object ClearAll : VoiceCommand
    data object Send : VoiceCommand
    /** plain dictation */
    data class Text(val text: String) : VoiceCommand
}

enum class VoiceClearMode { TRAILING, STRICT, OFF }

/** Pure matching of a (final or stable partial) transcript to a command. */
object VoiceCommandMatcher {
    private fun words(s: String) = s.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}\\s']"), " ")
        .split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** true if the transcript could still become a command, i.e. its last word is a command word (used for early stop) */
    fun endsWithCommandWord(transcript: String, clearMode: VoiceClearMode, sendAtEnd: Boolean): Boolean {
        val c = match(transcript, clearMode, sendAtEnd)
        return c !is VoiceCommand.Text
    }

    fun match(transcript: String, clearMode: VoiceClearMode, sendAtEnd: Boolean): VoiceCommand {
        val w = words(transcript)
        if (w.isEmpty()) return VoiceCommand.Text(transcript)
        val last = w.last()
        if (clearMode != VoiceClearMode.OFF) {
            if (w.size == 2 && w[0] == "clear" && (last == "all" || last == "everything")) return VoiceCommand.ClearAll
            if (w.size == 1 && last == "clear") return VoiceCommand.Clear
            if (clearMode == VoiceClearMode.TRAILING && last == "clear") return VoiceCommand.Clear
        }
        if (last == "send" && (w.size == 1 || sendAtEnd)) return VoiceCommand.Send
        return VoiceCommand.Text(transcript)
    }

    /** the dictated text before a trailing command word, for send-at-end ("see you soon send") */
    fun textBeforeLastWord(transcript: String): String {
        val t = transcript.trimEnd()
        val i = t.lastIndexOfAny(charArrayOf(' ', '\t', '\n'))
        return if (i < 0) "" else t.substring(0, i).trimEnd(' ', ',', '.')
    }
}

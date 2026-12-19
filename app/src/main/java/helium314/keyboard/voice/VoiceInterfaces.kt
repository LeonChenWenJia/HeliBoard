// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

/** Speech recognizer backend. Phase 0: system SpeechRecognizer; later: sherpa-onnx. All methods are called on the main thread. */
interface AsrEngine {
    interface Listener {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    /** Begin listening; results are delivered to [listener] until [stop], [cancel] or a final/error result. */
    fun start(listener: Listener)
    /** Stop listening, a final result is still delivered. */
    fun stop()
    /** Stop listening and discard any result. */
    fun cancel()
    fun destroy()
}

/** Cleans up a final transcript before it is committed. [textBeforeCursor] is the editor text before the cursor (may be empty). */
fun interface TranscriptPostProcessor {
    fun process(text: String, textBeforeCursor: CharSequence): String
}

/** Something to do to the editor after recognition. */
sealed interface VoiceAction {
    data class Commit(val text: String) : VoiceAction
}

/** Turns a (post-processed) final transcript into editor actions. */
fun interface CommandGrammar {
    fun parse(text: String): List<VoiceAction>
}

/** Phase 0 grammar: no commands, everything is text. */
object PassthroughGrammar : CommandGrammar {
    override fun parse(text: String) = if (text.isBlank()) emptyList() else listOf(VoiceAction.Commit(text))
}

/** Phase 0 post-processing: capitalize the first letter at the start of a sentence. */
object RulesPostProcessor : TranscriptPostProcessor {
    override fun process(text: String, textBeforeCursor: CharSequence): String {
        val t = text.trim()
        if (t.isEmpty()) return t
        val before = textBeforeCursor.trimEnd()
        val sentenceStart = before.isEmpty() || before.last() in ".!?\n" || textBeforeCursor.endsWith("\n")
        return if (sentenceStart) t.replaceFirstChar { it.uppercaseChar() } else t
    }
}

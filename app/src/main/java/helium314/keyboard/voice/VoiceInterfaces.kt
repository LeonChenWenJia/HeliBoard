// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

/**
 * Speech recognizer backend: system SpeechRecognizer or sherpa-onnx.
 * All methods are called on the main thread, and [AsrEngine.Listener] callbacks are delivered on the main thread.
 */
interface AsrEngine {
    interface Listener {
        /** live (unstable) transcript of the current segment */
        fun onPartial(text: String)
        /** a finished segment; may be called several times per session (sherpa: at each endpoint) */
        fun onFinal(text: String)
        fun onError(message: String)
        /** the session is over, no more callbacks follow (after [stop] once the last final was delivered) */
        fun onEnded()
    }

    /** Begin listening until [stop], [cancel], an error, or the engine decides the session is over. */
    fun start(listener: Listener)
    /** Stop listening; remaining speech is still finalized and delivered. */
    fun stop()
    /** Stop listening and discard everything. */
    fun cancel()
    fun destroy()
}

/** Context for the post-processor: the text before the cursor in the editor (may be empty). */
fun interface TranscriptPostProcessor {
    fun process(text: String, textBeforeCursor: CharSequence): String
}

/** Something to do to the editor after recognition. */
sealed interface VoiceAction {
    /** Dictated text; goes through post-processing before it is committed. */
    data class Text(val text: String) : VoiceAction
    /** Text inserted as is (spoken punctuation, line breaks, list markers). [attachLeft] removes the space before it. */
    data class Literal(val text: String, val attachLeft: Boolean = true, val attachRight: Boolean = false) : VoiceAction
    /** List marker ("1. ", "- "); starts a new line unless already at one. */
    data class ListItem(val marker: String) : VoiceAction
    object Indent : VoiceAction
    object Unindent : VoiceAction
    /** Remove the last committed voice span. */
    object Undo : VoiceAction
    object DeleteLastWord : VoiceAction
    object GoToStart : VoiceAction
    object GoToEnd : VoiceAction
    /** Turn the last committed voice span into a list. */
    data class MakeList(val numbered: Boolean) : VoiceAction
}

/** Turns a final transcript into editor actions; commands are only detected here, never in partials. */
fun interface CommandGrammar {
    fun parse(text: String): List<VoiceAction>
}

/** Grammar without commands: everything is text. */
object PassthroughGrammar : CommandGrammar {
    override fun parse(text: String) = if (text.isBlank()) emptyList() else listOf(VoiceAction.Text(text.trim()))
}

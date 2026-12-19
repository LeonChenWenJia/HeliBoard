// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.Manifest
import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.permissions.PermissionsUtil

/**
 * State machine for in-app voice typing: idle -> listening -> processing -> idle.
 * Separate from the old mic key (KeyCode.VOICE_INPUT), which still switches to the shortcut IME.
 * Everything runs on the main thread.
 */
class VoiceModeController @JvmOverloads constructor(
    private val ime: LatinIME,
    private val engineFactory: () -> AsrEngine = { SpeechRecognizerEngine(ime) },
    private val postProcessor: TranscriptPostProcessor = RulesPostProcessor,
    private val grammar: CommandGrammar = PassthroughGrammar,
) : AsrEngine.Listener {
    enum class State { IDLE, LISTENING, PROCESSING }

    var state = State.IDLE
        private set
    private var engine: AsrEngine? = null
    private var view: VoiceModeView? = null

    /** Tapping the key while voice mode is active finishes the utterance. */
    fun toggle() = when (state) {
        State.IDLE -> start()
        State.LISTENING -> done()
        State.PROCESSING -> {}
    }

    fun start() {
        if (state != State.IDLE) return
        if (!PermissionsUtil.checkAllPermissionsGranted(ime, Manifest.permission.RECORD_AUDIO)) {
            ime.startActivity(Intent(ime, VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val wrapper = KeyboardSwitcher.getInstance().wrapperView
        if (wrapper == null) return
        val v = VoiceModeView(ime, ::cancel, ::done)
        v.setStatus(ime.getString(R.string.voice_mode_listening))
        wrapper.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view = v
        state = State.LISTENING
        engine = engineFactory().also { it.start(this) }
    }

    /** Stop listening; the final result is committed when it arrives. */
    fun done() {
        if (state != State.LISTENING) return
        state = State.PROCESSING
        view?.setStatus(ime.getString(R.string.voice_mode_processing))
        engine?.stop()
    }

    fun cancel() {
        engine?.cancel()
        finish()
    }

    /** Release everything, e.g. when the input view goes away. */
    fun finish() {
        engine?.destroy()
        engine = null
        view?.let { (it.parent as? ViewGroup)?.removeView(it) }
        view = null
        state = State.IDLE
    }

    override fun onPartial(text: String) {
        if (state == State.LISTENING) view?.setStatus(text)
    }

    override fun onFinal(text: String) {
        val before = ime.currentInputConnection?.getTextBeforeCursor(8, 0) ?: ""
        val processed = postProcessor.process(text, before)
        for (action in grammar.parse(processed)) when (action) {
            is VoiceAction.Commit -> {
                val needsSpace = before.isNotEmpty() && !before.last().isWhitespace()
                ime.onTextInput(if (needsSpace) " " + action.text else action.text)
            }
        }
        finish()
    }

    override fun onError(message: String) {
        Toast.makeText(ime, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}

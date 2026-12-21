// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.Manifest
import android.content.Intent
import android.util.Log
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.permissions.PermissionsUtil
import helium314.keyboard.latin.utils.prefs
import java.util.concurrent.Executors

/**
 * State machine for in-app voice typing: idle -> listening -> processing -> idle.
 * Separate from the old mic key (KeyCode.VOICE_INPUT), which still switches to the shortcut IME.
 *
 * Threading: the engine and all editor access are on the main thread; the pipeline (fuzzy correction, grammar,
 * post-processing, possibly a network call) runs on one serial background thread so segments stay in order.
 */
class VoiceModeController(private val ime: LatinIME) : AsrEngine.Listener {
    enum class State { IDLE, LISTENING, PROCESSING }

    var state = State.IDLE
        private set
    private var engine: AsrEngine? = null
    private var view: VoiceModeView? = null
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "voice-pipeline") }
    private var pipeline: VoicePipeline? = null
    private var grammar = TalonGrammar()
    /** exact strings committed in this session, newest last; session-scoped undo */
    private val spans = ArrayDeque<String>()
    private var session = 0
    private var editorRevision = 0
    private var applyingVoice = false
    private var voiceSelection: Pair<Int, Int>? = null
    private var segmentRevision: Int? = null
    private var segmentSnapshot: EditorSnapshot? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Short: stops after the first utterance. Otherwise runs until done or back. */
    private var short = false

    /** Tapping the key while voice mode is active finishes the utterance. */
    fun toggle(short: Boolean) = when (state) {
        State.IDLE -> start(short)
        State.LISTENING -> done()
        State.PROCESSING -> {}
    }

    fun start(short: Boolean, sourceOverride: (() -> PcmSource)? = null) {
        if (state != State.IDLE) return
        this.short = short
        if (sourceOverride == null && !PermissionsUtil.checkAllPermissionsGranted(ime, Manifest.permission.RECORD_AUDIO)) {
            ime.startActivity(Intent(ime, VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val wrapper = KeyboardSwitcher.getInstance().wrapperView ?: return
        val container = wrapper.parent as? LinearLayout ?: return
        val prefs = VoicePrefs(ime.prefs())
        val hotwords = HotwordSource.load(ime, prefs)
        segmentRevision = null
        segmentSnapshot = null
        grammar = TalonGrammar()
        pipeline = VoicePipeline(
            if (hotwords.isEmpty()) null else FuzzyCorrector(hotwords),
            if (prefs.commands) grammar else PassthroughGrammar,
            postProcessor(prefs),
        )
        session++
        spans.clear()
        noSpaceNext = false
        val v = VoiceModeView(ime, ::cancel, ::retry, ::done)
        v.setStatus(ime.getString(R.string.voice_mode_listening))
        container.addView(v, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view = v
        state = State.LISTENING
        val e = createEngine(prefs, hotwords, sourceOverride)
        engine = e
        e.start(this)
    }

    private fun createEngine(prefs: VoicePrefs, hotwords: List<String>, source: (() -> PcmSource)?): AsrEngine {
        if (prefs.engine == "sherpa") {
            if (ModelManager.isInstalled(ime)) return if (source != null) SherpaAsrEngine(ime, hotwords, source) else SherpaAsrEngine(ime, hotwords)
            Toast.makeText(ime, R.string.voice_model_missing, Toast.LENGTH_LONG).show()
        }
        return SpeechRecognizerEngine(ime)
    }

    private fun postProcessor(prefs: VoicePrefs): TranscriptPostProcessor {
        val rules = RulesPostProcessor(prefs.finalPeriod)
        return when (prefs.postProcessing) {
            "cloud" -> if (prefs.cloudUrl.isBlank()) rules else CloudPostProcessor(prefs.cloudUrl, prefs.cloudKey, prefs.cloudModel, rules)
            "llm" -> GeminiNanoPostProcessor(rules)
            else -> rules
        }
    }

    /** Stop listening; remaining speech is finalized and committed. */
    fun done() {
        if (state != State.LISTENING) return
        state = State.PROCESSING
        view?.setStatus(ime.getString(R.string.voice_mode_processing))
        view?.setListening(false)
        engine?.stop()
    }

    fun cancel() {
        session++ // drops results of segments still in the pipeline
        engine?.cancel()
        finish()
    }

    fun retry() {
        if (state == State.IDLE) return
        val s = short
        cancel()
        start(s)
    }

    /** Release everything, e.g. when the input view goes away. */
    private fun finish() {
        engine?.destroy()
        engine = null
        view?.let { (it.parent as? ViewGroup)?.removeView(it) }
        view = null
        state = State.IDLE
    }

    override fun onPartial(text: String) {
        if (state == State.LISTENING) {
            if (segmentRevision == null) {
                segmentRevision = editorRevision
                segmentSnapshot = editorSnapshot()
            }
            view?.setStatus("${ime.getString(R.string.voice_mode_listening)} $text")
        }
    }

    override fun onFinal(text: String) {
        if (short && text.isNotBlank()) mainHandler.post { done() }
        val my = session
        val p = pipeline ?: return
        val before = textBefore()
        val revision = segmentRevision ?: editorRevision
        val snapshot = if (segmentRevision != null) segmentSnapshot else editorSnapshot()
        segmentRevision = null
        segmentSnapshot = null
        worker.execute {
            val out = runCatching { p.run(text, before) }.getOrElse { Log.e(TAG, "pipeline failed", it); null } ?: return@execute
            mainHandler.post {
                if (my != session) return@post
                val commandsSafe = revision == editorRevision && snapshot != null && snapshot == editorSnapshot()
                applyingVoice = true
                try {
                    safeVoiceActions(out.actions, commandsSafe).forEach(::execute)
                } finally {
                    voiceSelection = editorSnapshot()?.let { it.start to it.end }
                    applyingVoice = false
                }
                view?.setSuggestions(out.suggestions, ::applySuggestion)
                if (state == State.LISTENING) view?.setStatus(ime.getString(R.string.voice_mode_listening))
            }
        }
    }

    private fun restartEngine() {
        val prefs = VoicePrefs(ime.prefs())
        engine?.destroy()
        val e = createEngine(prefs, HotwordSource.load(ime, prefs), null)
        engine = e
        e.start(this)
    }

    override fun onError(message: String) {
        Log.i(TAG, "engine error: $message (short=$short, state=$state)")
        if (!short && state == State.LISTENING && message == SpeechRecognizerEngine.NO_MATCH) { restartEngine(); return }
        Toast.makeText(ime, message, Toast.LENGTH_SHORT).show()
        session++
        finish()
    }

    override fun onEnded() {
        Log.i(TAG, "engine ended (short=$short, state=$state)")
        if (!short && state == State.LISTENING && engine is SpeechRecognizerEngine) { restartEngine(); return }
        val my = session
        // queue behind segments still being post-processed
        worker.execute { mainHandler.post { if (my == session) finish() } }
    }

    private fun textBefore(): CharSequence = ime.currentInputConnection?.getTextBeforeCursor(64, 0) ?: ""

    private data class EditorSnapshot(val text: String, val start: Int, val end: Int)

    private fun editorSnapshot(): EditorSnapshot? {
        val extracted = ime.currentInputConnection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return null
        return EditorSnapshot(extracted.text?.toString() ?: return null, extracted.selectionStart, extracted.selectionEnd)
    }

    /** Called for manual input and selection changes, invalidating pending editor commands and undo. */
    fun editorChanged() {
        if (state == State.IDLE || applyingVoice) return
        editorRevision++
        spans.clear()
        view?.setSuggestions(emptyList(), ::applySuggestion)
    }

    fun selectionChanged(start: Int, end: Int) {
        if (voiceSelection == (start to end)) {
            voiceSelection = null
            return
        }
        voiceSelection = null
        editorChanged()
    }

    private fun execute(a: VoiceAction) {
        when (a) {
            is VoiceAction.Text -> commit(a.text, attachLeft = false)
            is VoiceAction.Literal -> commit(a.text, a.attachLeft, a.attachRight)
            is VoiceAction.ListItem -> {
                val before = textBefore()
                commit((if (before.isEmpty() || before.endsWith("\n")) "" else "\n") + a.marker, attachLeft = true)
            }
            VoiceAction.Indent -> editLineStart(indent = true)
            VoiceAction.Unindent -> editLineStart(indent = false)
            VoiceAction.Undo -> undoLast()
            VoiceAction.DeleteLastWord -> { spans.clear(); ime.onCodeInput(KeyCode.DELETE_WORD, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false) }
            VoiceAction.GoToStart -> navigate(KeyCode.MOVE_START_OF_PAGE)
            VoiceAction.GoToEnd -> navigate(KeyCode.MOVE_END_OF_PAGE)
            is VoiceAction.MakeList -> makeList(a.numbered)
        }
    }

    /** The previous literal wants the next text attached to it (hyphen, open quote, ...). */
    private var noSpaceNext = false

    private fun commit(text: String, attachLeft: Boolean, attachRight: Boolean = false) {
        val before = textBefore()
        val lead = if (!attachLeft && !noSpaceNext && before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val s = lead + text
        ime.onTextInput(s)
        spans.addLast(s)
        noSpaceNext = attachRight
    }

    /** Indent inserts a Tab at the start of the current line, unindent removes one Tab (or up to 4 spaces) there. */
    private fun editLineStart(indent: Boolean) {
        spans.clear()
        val ic = ime.currentInputConnection ?: return
        val ext = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return
        if (ext.selectionStart != ext.selectionEnd) return
        val text = ext.text.toString()
        val cursor = ext.selectionStart
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val abs = ext.startOffset + lineStart
        ic.beginBatchEdit()
        if (indent) {
            ic.setSelection(abs, abs)
            ic.commitText("\t", 1)
            ic.setSelection(ext.startOffset + cursor + 1, ext.startOffset + cursor + 1)
        } else {
            val n = if (text.startsWith("\t", lineStart)) 1 else text.drop(lineStart).take(4).takeWhile { it == ' ' }.length
            if (n > 0) {
                ic.setSelection(abs, abs + n)
                ic.commitText("", 1)
                val c = ext.startOffset + maxOf(cursor - n, lineStart)
                ic.setSelection(c, c)
            }
        }
        ic.endBatchEdit()
    }

    /** Removes the last committed span if it is still right before the cursor (the app may have edited the text meanwhile). */
    private fun undoLast(): String? {
        val snapshot = editorSnapshot() ?: return null
        if (snapshot.start != snapshot.end) return null
        val s = spans.removeLastOrNull() ?: return null
        val before = ime.currentInputConnection?.getTextBeforeCursor(s.length, 0) ?: return null
        if (before.toString() != s) { spans.clear(); return null }
        repeat(s.codePointCount(0, s.length)) {
            ime.onCodeInput(KeyCode.DELETE, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
        }
        return s
    }

    private fun navigate(code: Int) {
        spans.clear()
        ime.onCodeInput(code, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    private fun makeList(numbered: Boolean) {
        val s = undoLast() ?: return
        val items = s.trim().split(Regex(",\\s*|\\s+and\\s+|\\n")).filter { it.isNotBlank() }
        val list = items.mapIndexed { i, it -> "\n" + (if (numbered) "${i + 1}. " else "- ") + it.trim().replaceFirstChar { c -> c.uppercaseChar() } }.joinToString("")
        commit(list, attachLeft = true)
    }

    private fun applySuggestion(s: FuzzyCorrector.Suggestion) {
        val last = spans.lastOrNull() ?: return
        if (!last.contains(s.heard)) return
        applyingVoice = true
        try {
            undoLast() ?: return
            commit(last.replace(s.heard, s.candidate), attachLeft = true)
        } finally {
            voiceSelection = editorSnapshot()?.let { it.start to it.end }
            applyingVoice = false
        }
    }

    /** Debug hook: transcribes a WAV file as if it was spoken. */
    fun startFromWav(path: String) = start(false) { WavSource(java.io.File(path)) }

    companion object { private const val TAG = "VoiceMode" }
}

/** Dictation still targets the current cursor, but stale editing commands must not run. */
internal fun safeVoiceActions(actions: List<VoiceAction>, commandsSafe: Boolean): List<VoiceAction> =
    if (commandsSafe) actions else actions.filter { it is VoiceAction.Text || it is VoiceAction.Literal }

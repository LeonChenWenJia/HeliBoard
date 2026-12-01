// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.EditorInfo
import androidx.core.content.ContextCompat
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs

/**
 * Built-in continuous voice dictation with the voice commands "send" and "clear".
 * Final results are committed as normal text, the current partial result is composing text.
 */
class VoiceInputController(
    private val ime: LatinIME,
    private val conn: RichInputConnection,
    private val commitPendingWord: Runnable,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var listening = false
    private var silentRestarts = 0
    /** text committed in this voice session, including a possible leading space */
    private val committed = StringBuilder()
    private var partial = ""
    private var stablePartial: String? = null
    private var lastCleared: String? = null

    val isActive get() = active

    /** @return false if built-in voice input is not used and the caller should fall back to the shortcut IME */
    fun toggle(): Boolean {
        if (active) { stop(); return true }
        if (!isBuiltInAvailable(ime)) return false
        if (ContextCompat.checkSelfPermission(ime, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            chip(ime.getString(R.string.voice_permission_needed), 3000)
            ime.startActivity(Intent(ime, VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
        start()
        return true
    }

    private fun start() {
        commitPendingWord.run()
        conn.finishComposingText()
        committed.setLength(0)
        partial = ""
        silentRestarts = 0
        active = true
        recognizer = SpeechRecognizer.createSpeechRecognizer(ime).also { it.setRecognitionListener(listener) }
        listen()
    }

    private fun listen() {
        val r = recognizer ?: return
        showListening()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ime.packageName)
        runCatching { RichInputMethodManager.getInstance().currentSubtypeLocale.toLanguageTag() }.getOrNull()
            ?.let { intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
        listening = true
        stablePartial = null
        r.startListening(intent)
    }

    /** ends the session, keeping what was dictated */
    fun stop() {
        if (!active) return
        active = false
        listening = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        if (partial.isNotEmpty()) commitPartial()
        conn.finishComposingText()
        KeyboardSwitcher.getInstance().showVoiceChip(null)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (!active || !listening) return
            val text = partialResults?.firstResult() ?: return
            handleTranscript(text, false)
        }

        override fun onResults(results: Bundle?) {
            if (!active || !listening) return
            handler.removeCallbacks(stableRunnable)
            val text = results?.firstResult()
            if (text.isNullOrBlank()) { onSilence(); return }
            silentRestarts = 0
            handleTranscript(text, true)
            if (active) listen()
        }

        override fun onError(error: Int) {
            if (!active || !listening) return
            handler.removeCallbacks(stableRunnable)
            Log.i(TAG, "recognizer error $error")
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onSilence()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stop()
                    toggle()
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> {
                    // recreate once
                    recognizer?.destroy()
                    recognizer = SpeechRecognizer.createSpeechRecognizer(ime).also { it.setRecognitionListener(this) }
                    if (++silentRestarts > 3) fail() else handler.postDelayed({ if (active) listen() }, 300)
                }
                else -> fail()
            }
        }
    }

    private fun Bundle.firstResult() = getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun fail() {
        stop()
        chip(ime.getString(R.string.voice_error), 2500)
    }

    /** nothing heard: keep listening for a while, then end the session */
    private fun onSilence() {
        if (partial.isNotEmpty()) commitPartial()
        if (++silentRestarts > 3) { stop(); return }
        listen()
    }

    private val stableRunnable = Runnable {
        val text = stablePartial ?: return@Runnable
        if (!active || !listening) return@Runnable
        // stable command word: don't wait for the (late) endpoint of the recognizer
        listening = false
        recognizer?.cancel()
        handleTranscript(text, true)
        if (active) listen()
    }

    private fun handleTranscript(text: String, final: Boolean) {
        val s = ime.prefs()
        val clearMode = when (s.getString(Settings.PREF_VOICE_CLEAR_MODE, Defaults.PREF_VOICE_CLEAR_MODE)) {
            "strict" -> VoiceClearMode.STRICT
            "off" -> VoiceClearMode.OFF
            else -> VoiceClearMode.TRAILING
        }
        val sendAtEnd = s.getBoolean(Settings.PREF_VOICE_SEND_AT_END, Defaults.PREF_VOICE_SEND_AT_END)
        val command = VoiceCommandMatcher.match(text, clearMode, sendAtEnd)
        Log.i(TAG, "transcript final=$final words=${text.trim().split(Regex("\\s+")).size} command=${command::class.simpleName}")
        if (command is VoiceCommand.Text) {
            handler.removeCallbacks(stableRunnable)
            stablePartial = null
            partial = text.trim()
            if (final) commitPartial() else showPartial()
            return
        }
        if (!final) {
            // wait until the partial stays the same, then act
            if (text != stablePartial) {
                stablePartial = text
                handler.removeCallbacks(stableRunnable)
                handler.postDelayed(stableRunnable, STABLE_MS)
            }
            return
        }
        handler.removeCallbacks(stableRunnable)
        stablePartial = null
        when (command) {
            VoiceCommand.Clear -> clear()
            VoiceCommand.ClearAll -> clearAll()
            VoiceCommand.Send -> {
                // with "send at end" there may be text in front of the command word
                partial = VoiceCommandMatcher.textBeforeLastWord(text)
                send()
            }
            is VoiceCommand.Text -> {}
        }
    }

    private fun prefix(): String {
        if (committed.isNotEmpty()) return " "
        val before = conn.getTextBeforeCursor(1, 0)
        return if (!before.isNullOrEmpty() && !before[0].isWhitespace()) " " else ""
    }

    private fun showPartial() {
        if (partial.isEmpty()) return
        conn.setComposingText(prefix() + partial, 1)
    }

    private fun commitPartial() {
        if (partial.isEmpty()) return
        val piece = prefix() + partial
        conn.commitText(piece, 1)
        committed.append(piece)
        partial = ""
    }

    private fun clear() {
        // remove the composing partial and everything committed in this session
        partial = ""
        conn.setComposingText("", 1)
        val len = committed.length
        if (len > 0 && conn.getTextBeforeCursor(len, 0)?.toString() == committed.toString()) {
            conn.deleteTextBeforeCursor(len)
            offerUndo(committed.toString())
        }
        committed.setLength(0)
    }

    private fun clearAll() {
        partial = ""
        conn.setComposingText("", 1)
        conn.finishComposingText()
        val before = conn.getTextBeforeCursor(MAX_FIELD, 0) ?: return
        val after = conn.getTextAfterCursor(MAX_FIELD, 0) ?: ""
        val total = before.length + after.length
        if (total == 0) return
        val all = before.toString() + after
        conn.setSelection(total, total)
        conn.deleteTextBeforeCursor(total)
        committed.setLength(0)
        offerUndo(all)
    }

    /** @return whether the send action was performed */
    private fun send(): Boolean {
        commitPartial()
        conn.finishComposingText()
        val ei: EditorInfo? = ime.currentInputEditorInfo
        val actionId = InputTypeUtils.getImeOptionsActionIdFromEditorInfo(ei)
        Log.i(TAG, "send: actionId=$actionId imeOptions=${ei?.imeOptions?.toString(16)} pkg=${ei?.packageName}")
        when {
            ei != null && actionId == InputTypeUtils.IME_ACTION_CUSTOM_LABEL -> conn.performEditorAction(ei.actionId)
            actionId != EditorInfo.IME_ACTION_NONE -> conn.performEditorAction(actionId)
            else -> {
                chip(ime.getString(R.string.voice_no_send_action), 2500)
                return false
            }
        }
        stop()
        return true
    }

    private fun offerUndo(text: String) {
        lastCleared = text
        chip("${ime.getString(R.string.voice_cleared)} · ${ime.getString(R.string.voice_undo)}", 4000) {
            lastCleared?.let { conn.commitText(it, 1) }
            lastCleared = null
            if (active) showListening() else KeyboardSwitcher.getInstance().showVoiceChip(null)
        }
    }

    private fun showListening() = KeyboardSwitcher.getInstance().showVoiceChip(ime.getString(R.string.voice_listening))

    private fun chip(text: String, durationMs: Long, onClick: (() -> Unit)? = null) {
        val ks = KeyboardSwitcher.getInstance()
        ks.showVoiceChip(text, onClick)
        handler.postDelayed({
            if (active) showListening() else ks.showVoiceChip(null)
        }, durationMs)
    }

    companion object {
        private const val TAG = "VoiceInput"
        private const val STABLE_MS = 700L
        private const val MAX_FIELD = 100_000

        /** built-in voice input is enabled and a recognition service is installed */
        @JvmStatic
        fun isBuiltInAvailable(context: Context) =
            context.prefs().getBoolean(Settings.PREF_VOICE_BUILTIN, Defaults.PREF_VOICE_BUILTIN)
                && SpeechRecognizer.isRecognitionAvailable(context)
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** [AsrEngine] backed by the system [SpeechRecognizer] (whatever recognition service is installed). */
class SpeechRecognizerEngine(private val context: Context) : AsrEngine {
    private var recognizer: SpeechRecognizer? = null
    private var listener: AsrEngine.Listener? = null

    override fun start(listener: AsrEngine.Listener) {
        destroy()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("No speech recognition service available")
            return
        }
        this.listener = listener
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                first(partialResults)?.let { this@SpeechRecognizerEngine.listener?.onPartial(it) }
            }
            override fun onResults(results: Bundle?) {
                this@SpeechRecognizerEngine.listener?.run { onFinal(first(results) ?: ""); onEnded() }
            }
            override fun onError(error: Int) {
                this@SpeechRecognizerEngine.listener?.onError(errorName(error))
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        })
    }

    override fun stop() { recognizer?.stopListening() }

    override fun cancel() {
        listener = null
        recognizer?.cancel()
        destroy()
    }

    override fun destroy() {
        listener = null
        recognizer?.destroy()
        recognizer = null
    }

    private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun errorName(e: Int) = when (e) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NO_MATCH
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission missing"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error"
        SpeechRecognizer.ERROR_AUDIO -> "Audio error"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
        else -> "Speech recognition error ($e)"
    }

    companion object { const val NO_MATCH = "Didn't catch that" }
}

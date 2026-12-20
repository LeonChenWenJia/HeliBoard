// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.util.Log
import helium314.keyboard.latin.BuildConfig
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * On-device cleanup through Gemini Nano (ML Kit GenAI Prompt API, runs in AICore). Same prompt as [CloudPostProcessor].
 * Any failure, timeout or unavailable model falls back to [fallback] (rules-only). Blocking: call from a background thread.
 */
class GeminiNanoPostProcessor(
    private val fallback: TranscriptPostProcessor,
    private val timeoutMs: Long = 3000,
) : TranscriptPostProcessor {
    override fun process(text: String, textBeforeCursor: CharSequence): String {
        val t0 = System.nanoTime()
        val rules = fallback.process(text, textBeforeCursor)
        val rulesMs = (System.nanoTime() - t0) / 1_000_000
        if (android.os.Build.VERSION.SDK_INT < 26) return rules
        return try {
            val t1 = System.nanoTime()
            val out = runBlocking { withTimeout(timeoutMs) { generate(rules) } }?.takeIf { it.isNotBlank() } ?: rules
            if (BuildConfig.DEBUG) Log.i(TAG, "compare\nRAW  : $text\nRULES: $rules (${rulesMs} ms)\nNANO : $out (${(System.nanoTime() - t1) / 1_000_000} ms)")
            out
        } catch (e: Throwable) {
            Log.w(TAG, "gemini nano cleanup failed, using rules: $e")
            rules
        }
    }

    private suspend fun generate(text: String): String? {
        val model = Generation.getClient()
        try {
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return null
            val t0 = System.nanoTime()
            val out = model.generateContent(generateContentRequest(TextPart("${CloudPostProcessor.PROMPT}\n\nTranscript:\n$text")) {
                temperature = 0.2f
            }).candidates.firstOrNull()?.text?.trim()
            Log.i(TAG, "generated in ${(System.nanoTime() - t0) / 1_000_000} ms")
            return out
        } finally {
            model.close()
        }
    }

    companion object {
        const val TAG = "VoiceNano"

        /** One of "available", "downloadable", "downloading", "unavailable" or "error: ...". */
        suspend fun status(): String {
            if (android.os.Build.VERSION.SDK_INT < 26) return "unavailable"
            val model = Generation.getClient()
            return try {
                when (model.checkStatus()) {
                    FeatureStatus.AVAILABLE -> "available"
                    FeatureStatus.DOWNLOADABLE -> "downloadable"
                    FeatureStatus.DOWNLOADING -> "downloading"
                    else -> "unavailable"
                }
            } catch (e: Throwable) { "error: $e" } finally { model.close() }
        }

        /** Downloads the model (only call from a foreground UI); returns null on success or an error message. */
        suspend fun download(onProgress: (Long) -> Unit): String? {
            val model = Generation.getClient()
            return try {
                var err: String? = null
                model.download().collect { s ->
                    when (s) {
                        is DownloadStatus.DownloadProgress -> onProgress(s.totalBytesDownloaded)
                        is DownloadStatus.DownloadFailed -> err = s.e.toString()
                        else -> {}
                    }
                }
                err
            } catch (e: Throwable) { e.toString() } finally { model.close() }
        }
    }
}

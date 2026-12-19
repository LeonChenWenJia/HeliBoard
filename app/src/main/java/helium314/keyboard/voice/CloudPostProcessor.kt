// SPDX-License-Identifier: GPL-3.0-only
// The cleanup prompt follows the design of the transcript cleanup prompt of Handy (https://github.com/cjpais/Handy, MIT):
// fix punctuation, casing and filler words, never rewrite content.
package helium314.keyboard.voice

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opt-in cleanup through a user-configured OpenAI-compatible chat completions endpoint ([VoicePrefs.cloudUrl]).
 * Sends only the dictated text segment. A hard timeout falls back to [fallback] (rules-only).
 * Blocking: call from a background thread.
 */
class CloudPostProcessor(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val fallback: TranscriptPostProcessor,
    private val timeoutMs: Int = 3000,
) : TranscriptPostProcessor {
    override fun process(text: String, textBeforeCursor: CharSequence): String {
        val rules = fallback.process(text, textBeforeCursor)
        return try {
            val c = URL(baseUrl.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (apiKey.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $apiKey")
            c.outputStream.use { it.write(buildRequest(model, rules).toByteArray()) }
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            parseResponse(c.inputStream.bufferedReader().readText()) ?: rules
        } catch (e: Exception) {
            Log.w("VoiceCloud", "cloud cleanup failed, using rules: ${e.message}")
            rules
        }
    }

    companion object {
        const val PROMPT = "You clean up speech-to-text transcripts. Fix punctuation, capitalization and obvious recognition " +
            "slips, and remove filler words. Do not rewrite, summarize, translate or add content. " +
            "Reply with only the cleaned text."

        fun buildRequest(model: String, text: String): String = JSONObject()
            .put("model", model).put("temperature", 0)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", PROMPT))
                .put(JSONObject().put("role", "user").put("content", text)))
            .toString()

        fun parseResponse(body: String): String? = runCatching {
            JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}

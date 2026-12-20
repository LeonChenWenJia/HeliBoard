// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.SharedPreferences
import androidx.core.content.edit

/** Preferences of the voice layer, all with safe (private, offline, off) defaults. */
class VoicePrefs(private val prefs: SharedPreferences) {
    /** "sherpa" (needs the downloaded model, falls back to the system recognizer) or "system" */
    var engine: String
        get() = prefs.getString(ENGINE, "sherpa")!!
        set(v) = prefs.edit { putString(ENGINE, v) }
    /** "rules" (default), "cloud" or "llm" */
    var postProcessing: String
        get() = prefs.getString(POST, "rules")!!
        set(v) = prefs.edit { putString(POST, v) }
    var finalPeriod: Boolean
        get() = prefs.getBoolean(FINAL_PERIOD, false)
        set(v) = prefs.edit { putBoolean(FINAL_PERIOD, v) }
    var commands: Boolean
        get() = prefs.getBoolean(COMMANDS, true)
        set(v) = prefs.edit { putBoolean(COMMANDS, v) }
    var hotwordsDictionary: Boolean
        get() = prefs.getBoolean(HOT_DICT, true)
        set(v) = prefs.edit { putBoolean(HOT_DICT, v) }
    /** needs READ_CONTACTS, which is requested when the user turns this on */
    var hotwordsContacts: Boolean
        get() = prefs.getBoolean(HOT_CONTACTS, false)
        set(v) = prefs.edit { putBoolean(HOT_CONTACTS, v) }
    /** legacy voice-only list (one per line); only read to migrate it into the user dictionary */
    var hotwordsCustom: String
        get() = prefs.getString(HOT_CUSTOM, "")!!
        set(v) = prefs.edit { putString(HOT_CUSTOM, v) }
    var cloudUrl: String
        get() = prefs.getString(CLOUD_URL, "https://api.openai.com/v1")!!
        set(v) = prefs.edit { putString(CLOUD_URL, v) }
    var cloudKey: String
        get() = prefs.getString(CLOUD_KEY, "")!!
        set(v) = prefs.edit { putString(CLOUD_KEY, v) }
    var cloudModel: String
        get() = prefs.getString(CLOUD_MODEL, "gpt-4o-mini")!!
        set(v) = prefs.edit { putString(CLOUD_MODEL, v) }

    companion object {
        const val ENGINE = "voice_engine"
        const val POST = "voice_post_processing"
        const val FINAL_PERIOD = "voice_final_period"
        const val COMMANDS = "voice_commands"
        const val HOT_DICT = "voice_hotwords_dictionary"
        const val HOT_CONTACTS = "voice_hotwords_contacts"
        const val HOT_CUSTOM = "voice_hotwords_custom"
        const val CLOUD_URL = "voice_cloud_url"
        const val CLOUD_KEY = "voice_cloud_key"
        const val CLOUD_MODEL = "voice_cloud_model"
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.Manifest
import android.content.Context
import android.provider.ContactsContract
import android.provider.UserDictionary
import helium314.keyboard.latin.permissions.PermissionsUtil

/** Collects hotwords: the user dictionary (Personal dictionary) and (opt-in, own permission) contact names. */
object HotwordSource {
    private const val MAX = 200
    const val SOURCE_DICTIONARY = "user dictionary"
    const val SOURCE_CONTACTS = "contacts"
    private const val ADDED_FREQUENCY = 250

    /** One hotword candidate with where it came from; [locale] and [frequency] are empty for contacts. */
    data class Entry(val word: String, val source: String, val locale: String, val frequency: String)

    fun load(context: Context, prefs: VoicePrefs): List<String> = candidates(context, prefs).map { it.word }.let(::finalList)

    /** Dedupe, minimum length and cap, as used by the recognizer. */
    fun finalList(words: List<String>): List<String> =
        words.map { it.trim() }.filter { it.length >= 3 }.distinctBy { it.lowercase() }.take(MAX)

    /** Every entry of every source [load] uses, before dedupe/length/cap. User dictionary first (most frequent first), then contacts. */
    fun candidates(context: Context, prefs: VoicePrefs): List<Entry> {
        migrateLegacyCustom(context, prefs)
        val result = ArrayList<Entry>()
        if (prefs.hotwordsDictionary) runCatching { result.addAll(userDictionary(context)) }
        if (prefs.hotwordsContacts && PermissionsUtil.checkAllPermissionsGranted(context, Manifest.permission.READ_CONTACTS))
            runCatching { result.addAll(contactNames(context).map { Entry(it, SOURCE_CONTACTS, "", "") }) }
        return result
    }

    /** One-time move of the old voice-only list into the user dictionary; the old pref is cleared once that worked. */
    fun migrateLegacyCustom(context: Context, prefs: VoicePrefs) {
        val old = prefs.hotwordsCustom
        if (old.isBlank()) return
        if (runCatching { addToUserDictionary(context, old.lines()) }.isSuccess) prefs.hotwordsCustom = ""
    }

    /** Adds words to the user dictionary (all languages), skipping ones already there (case-insensitive). Never deletes. Returns the number added. */
    fun addToUserDictionary(context: Context, words: List<String>): Int {
        val existing = HashSet<String>()
        context.contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null, null)?.use { c ->
            while (c.moveToNext()) existing.add(c.getString(0).lowercase())
        }
        var added = 0
        for (w in words.map { it.trim() }.filter { it.isNotEmpty() }) {
            if (!existing.add(w.lowercase())) continue
            UserDictionary.Words.addWord(context, w, ADDED_FREQUENCY, null, null)
            added++
        }
        return added
    }

    // most frequent first
    private fun userDictionary(context: Context): List<Entry> =
        context.contentResolver.query(UserDictionary.Words.CONTENT_URI,
            arrayOf(UserDictionary.Words.WORD, UserDictionary.Words.LOCALE, UserDictionary.Words.FREQUENCY), null, null,
            "${UserDictionary.Words.FREQUENCY} DESC")?.use { c ->
            buildList { while (c.moveToNext()) add(Entry(c.getString(0), SOURCE_DICTIONARY, c.getString(1) ?: "", c.getInt(2).toString())) }
        } ?: emptyList()

    private fun contactNames(context: Context): List<String> =
        context.contentResolver.query(ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME),
            "${ContactsContract.Data.MIMETYPE}=?", arrayOf(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
            "${ContactsContract.Data.TIMES_CONTACTED} DESC")?.use { c ->
            buildList {
                while (c.moveToNext() && size < MAX) {
                    c.getString(0)?.let { add(it) }
                    c.getString(1)?.let { add(it) }
                }
            }
        } ?: emptyList()
}

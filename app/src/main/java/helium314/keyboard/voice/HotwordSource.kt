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
    private const val ADDED_FREQUENCY = 250

    fun load(context: Context, prefs: VoicePrefs): List<String> {
        val result = LinkedHashSet<String>()
        migrateLegacyCustom(context, prefs)
        if (prefs.hotwordsDictionary) runCatching { result.addAll(userDictionary(context)) }
        if (prefs.hotwordsContacts && PermissionsUtil.checkAllPermissionsGranted(context, Manifest.permission.READ_CONTACTS))
            runCatching { result.addAll(contactNames(context)) }
        return result.map { it.trim() }.filter { it.length >= 3 }.distinctBy { it.lowercase() }.take(MAX)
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
    private fun userDictionary(context: Context): List<String> =
        context.contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null,
            "${UserDictionary.Words.FREQUENCY} DESC")?.use { c ->
            buildList { while (c.moveToNext() && size < MAX) add(c.getString(0)) }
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

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.Manifest
import android.content.Context
import android.provider.ContactsContract
import android.provider.UserDictionary
import helium314.keyboard.latin.permissions.PermissionsUtil

/** Collects hotwords: voice-only list, user dictionary, and (opt-in, own permission) contact names. */
object HotwordSource {
    private const val MAX = 200

    fun load(context: Context, prefs: VoicePrefs): List<String> {
        val result = LinkedHashSet<String>()
        prefs.hotwordsCustom.lines().forEach { result.add(it.trim()) }
        if (prefs.hotwordsDictionary) runCatching { result.addAll(userDictionary(context)) }
        if (prefs.hotwordsContacts && PermissionsUtil.checkAllPermissionsGranted(context, Manifest.permission.READ_CONTACTS))
            runCatching { result.addAll(contactNames(context)) }
        return result.filter { it.length >= 3 }.take(MAX)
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

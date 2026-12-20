// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.ContentValues
import android.content.Context
import android.provider.UserDictionary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.voice.HotwordSource

private class DictEntry(val id: Long, val word: String, val locale: String, val frequency: Int)

private fun loadEntries(context: Context): List<DictEntry> = runCatching {
    context.contentResolver.query(UserDictionary.Words.CONTENT_URI,
        arrayOf(UserDictionary.Words._ID, UserDictionary.Words.WORD, UserDictionary.Words.LOCALE, UserDictionary.Words.FREQUENCY),
        null, null, "UPPER(${UserDictionary.Words.WORD})")?.use { c ->
        buildList { while (c.moveToNext()) add(DictEntry(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3))) }
    }
}.getOrNull() ?: emptyList()

/** Editor for the Android user dictionary (the one HotwordSource reads): search, add, edit, delete, paste many. */
@Composable
fun VoiceDictionaryScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val entries = remember(version) { loadEntries(context) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<DictEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val shown = entries.filter { query.isBlank() || it.word.contains(query.trim(), ignoreCase = true) }

    SearchSettingsScreen(onClickBack = onClickBack, title = "User dictionary", settings = emptyList()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
            Text(if (query.isBlank()) "${entries.size} words" else "${shown.size} of ${entries.size} words", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { adding = true }) { Text("Add word") }
                OutlinedButton(onClick = { pasting = true }) { Text("Paste words") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            shown.forEach { e ->
                Column(Modifier.fillMaxWidth().clickable { editing = e }.padding(vertical = 6.dp)) {
                    Text(e.word)
                    Text("${e.locale.ifEmpty { "all languages" }}, frequency ${e.frequency}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (adding) WordDialog("Add word", "", onDismiss = { adding = false }, onSave = { w ->
        val n = HotwordSource.addToUserDictionary(context, listOf(w))
        message = if (n == 0) "\"${w.trim()}\" is already in the dictionary." else null
        version++
    })
    editing?.let { e ->
        WordDialog("Edit word", e.word, onDismiss = { editing = null }, onSave = { w ->
            val clash = entries.any { it.id != e.id && it.word.equals(w.trim(), ignoreCase = true) }
            if (clash) message = "\"${w.trim()}\" is already in the dictionary."
            else context.contentResolver.update(UserDictionary.Words.CONTENT_URI, ContentValues().apply {
                put(UserDictionary.Words.WORD, w.trim())
            }, "${UserDictionary.Words._ID}=?", arrayOf(e.id.toString()))
            version++
        }, onDelete = {
            context.contentResolver.delete(UserDictionary.Words.CONTENT_URI, "${UserDictionary.Words._ID}=?", arrayOf(e.id.toString()))
            version++
        })
    }
    if (pasting) WordDialog("Paste words, one per line", "", multiline = true, onDismiss = { pasting = false }, onSave = { text ->
        val n = HotwordSource.addToUserDictionary(context, text.lines())
        val total = text.lines().count { it.isNotBlank() }
        message = "Added $n, skipped ${total - n} duplicates."
        version++
    })
}

@Composable
private fun WordDialog(title: String, initial: String, multiline: Boolean = false, onDismiss: () -> Unit, onSave: (String) -> Unit, onDelete: (() -> Unit)? = null) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = !multiline, minLines = if (multiline) 6 else 1) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text); onDismiss() }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = { onDelete(); onDismiss() }) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

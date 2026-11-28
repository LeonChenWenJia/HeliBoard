// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.filePicker
import org.json.JSONArray
import org.json.JSONObject

/** Exports the text entries of the clipboard history to a JSON file, and imports such a file. Images are not part of it. */
@Composable
fun ClipboardExportImportPreference(setting: Setting) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    val exportLauncher = filePicker { uri ->
        try {
            val entries = ClipboardDao.getInstance(ctx)?.getAll()?.filter { it.filename == null && it.text != null } ?: emptyList()
            val array = JSONArray()
            entries.forEach {
                array.put(JSONObject().put("text", it.text).put("title", it.title).put("pinned", it.isPinned).put("timestamp", it.timeStamp))
            }
            ctx.contentResolver.openOutputStream(uri)?.use {
                it.write(JSONObject().put("version", 1).put("entries", array).toString(1).toByteArray())
            }
            toast(ctx.getString(R.string.clipboard_export_done, entries.size))
        } catch (e: Exception) {
            Log.w("ClipboardExport", "export failed", e)
            toast(ctx.getString(R.string.clipboard_export_import_error))
        }
    }
    val importLauncher = filePicker { uri ->
        try {
            val dao = ClipboardDao.getInstance(ctx) ?: throw IllegalStateException("no dao")
            val json = ctx.contentResolver.openInputStream(uri)?.use { it.reader().readText() } ?: throw IllegalStateException("no file")
            val array = JSONObject(json).getJSONArray("entries")
            var count = 0
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val text = o.optString("text", "")
                if (text.isEmpty() || dao.getAll().any { it.text == text }) continue
                dao.insertNewEntry(o.optLong("timestamp", System.currentTimeMillis()), o.optBoolean("pinned"), text, null, null, null,
                    if (o.isNull("title")) null else o.optString("title").takeIf { it.isNotBlank() })
                count++
            }
            toast(ctx.getString(R.string.clipboard_import_done, count))
        } catch (e: Exception) {
            Log.w("ClipboardExport", "import failed", e)
            toast(ctx.getString(R.string.clipboard_export_import_error))
        }
    }
    Preference(name = setting.title, onClick = { showDialog = true })
    if (showDialog) {
        ConfirmationDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.clipboard_export_import)) },
            content = { Text(stringResource(R.string.clipboard_export_import_message)) },
            confirmButtonText = stringResource(R.string.clipboard_export),
            neutralButtonText = stringResource(R.string.clipboard_import),
            onNeutral = {
                showDialog = false
                importLauncher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))
            },
            onConfirmed = {
                exportLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE, "clipboard_history.json"))
            }
        )
    }
}

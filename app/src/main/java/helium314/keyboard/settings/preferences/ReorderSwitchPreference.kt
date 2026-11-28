// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.settings.Settings
import androidx.compose.ui.res.painterResource
import helium314.keyboard.latin.utils.SHORTCUT_PREFIX
import helium314.keyboard.latin.utils.builtinShortcutIcon
import helium314.keyboard.latin.utils.isBuiltinShortcut
import helium314.keyboard.latin.utils.readToolbarShortcuts
import helium314.keyboard.latin.utils.removeToolbarShortcut
import helium314.keyboard.latin.utils.shortcutIconFile
import helium314.keyboard.latin.utils.syncShortcutToolbarEntries
import helium314.keyboard.settings.dialogs.AddToolbarShortcutDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.ReorderDialog
import helium314.keyboard.settings.GetIconOrEmpty

@Composable
fun ReorderSwitchPreference(setting: Setting, default: String) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Preference(
        name = setting.title,
        description = setting.description,
        onClick = { showDialog = true },
    )
    if (showDialog) {
        val ctx = LocalContext.current
        val prefs = ctx.prefs()
        syncShortcutToolbarEntries(prefs)
        val shortcuts = readToolbarShortcuts(prefs).associateBy { SHORTCUT_PREFIX + it.id }
        var showAdd by rememberSaveable { mutableStateOf(false) }
        val items = prefs.getString(setting.key, default)!!.split(Separators.ENTRY).map {
            val both = it.split(Separators.KV)
            KeyAndState(both.first(), both.last().toBoolean())
        }
        ReorderDialog(
            onConfirmed = { reorderedItems ->
                val value = reorderedItems.joinToString(Separators.ENTRY) { it.name + Separators.KV + it.state }
                prefs.edit { putString(setting.key, value) }
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
            },
            onDismissRequest = { showDialog = false },
            onNeutral = { prefs.edit { remove(setting.key)} },
            neutralButtonText = if (prefs.contains(setting.key)) stringResource(R.string.button_default) else null,
            items = items,
            title = { Text(setting.title) },
            displayItem = { item ->
                var checked by rememberSaveable { mutableStateOf(item.state) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shortcut = shortcuts[item.name]
                    if (shortcut != null) {
                        val builtin = isBuiltinShortcut(shortcut.id)
                        val bitmap = remember(shortcut.id) {
                            if (builtin) builtinShortcutIcon(ctx, shortcut) else BitmapFactory.decodeFile(shortcutIconFile(ctx, shortcut.id).path)
                        }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.size(24.dp))
                        else if (builtin) Image(painterResource(R.drawable.ic_link), null, Modifier.size(24.dp)) // app not installed
                        Text(shortcut.label, Modifier.weight(1f).padding(start = 8.dp))
                        if (!builtin) TextButton(onClick = { removeToolbarShortcut(ctx, shortcut.id); showDialog = false; KeyboardSwitcher.getInstance().setThemeNeedsReload() }) {
                            Text(stringResource(R.string.delete))
                        }
                    } else {
                    KeyboardIconsSet.instance.GetIconOrEmpty(item.name)
                    val text = item.name.lowercase().getStringResourceOrName("", ctx)
                    val actualText = if (text != item.name.lowercase()) text
                        else item.name.lowercase().getStringResourceOrName("popup_keys_", ctx)
                    Text(actualText, Modifier.weight(1f))
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = { item.state = it; checked = it }
                    )
                }
            },
            getKey = { it.name },
            footer = if (setting.key in shortcutPrefs) {
                { TextButton(onClick = { showAdd = true }) { Text(stringResource(R.string.toolbar_shortcuts_add)) } }
            } else null
        )
        if (showAdd) AddToolbarShortcutDialog(
            onDismissRequest = { showAdd = false },
            onAdded = { showAdd = false; showDialog = false; KeyboardSwitcher.getInstance().setThemeNeedsReload() }
        )
    }
}

private val shortcutPrefs = setOf(Settings.PREF_TOOLBAR_KEYS, Settings.PREF_PINNED_TOOLBAR_KEYS, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS)

private class KeyAndState(var name: String, var state: Boolean)

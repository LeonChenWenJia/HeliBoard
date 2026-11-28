// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.latin.utils.AppsUtils
import helium314.keyboard.latin.utils.addAppToolbarShortcut
import helium314.keyboard.latin.utils.addBitwardenToolbarShortcut
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.addToolbarShortcutFromResult
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.queryShortcutCreators
import helium314.keyboard.latin.utils.readToolbarShortcuts
import helium314.keyboard.latin.utils.removeToolbarShortcut

@Composable
private fun DrawableIcon(drawable: Drawable?) {
    if (drawable == null) return
    val bitmap = remember(drawable) { drawable.toBitmap(96, 96).asImageBitmap() }
    Image(bitmap, null, Modifier.size(32.dp))
}

/** Lets the user pick any installed app with a launcher icon. */
@Composable
private fun AppPickerDialog(onDismissRequest: () -> Unit, onPicked: (packageName: String, label: String) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { AppsUtils.getPackagesWithNameAndIcon(ctx.packageManager).sortedBy { it.second.lowercase() } }
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { },
        confirmButtonText = null,
        title = { Text("Choose an app") },
        content = {
            LazyColumn {
                items(apps, key = { it.first }) { (pkg, label, icon) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onPicked(pkg, label) }.padding(vertical = 6.dp)
                    ) {
                        DrawableIcon(icon)
                        Text(label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
    )
}

/** Icon of a shortcut key for settings lists: the app icon for built-in and app shortcuts, otherwise the saved icon. */
@Composable
fun ShortcutIcon(shortcut: helium314.keyboard.latin.utils.ToolbarShortcut) {
    val ctx = LocalContext.current
    val bitmap = remember(shortcut.id) {
        helium314.keyboard.latin.utils.builtinShortcutIcon(ctx, shortcut)
            ?: android.graphics.BitmapFactory.decodeFile(helium314.keyboard.latin.utils.shortcutIconFile(ctx, shortcut.id).path)
    }
    if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.size(24.dp))
}

/** Lets the user add a new shortcut key: the Bitwarden key or an app's CREATE_SHORTCUT activity. [onAdded] runs once a shortcut was saved. */
@Composable
fun AddToolbarShortcutDialog(onDismissRequest: () -> Unit, onAdded: () -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        if (addToolbarShortcutFromResult(ctx, result.data)) onAdded()
        else Toast.makeText(ctx, R.string.toolbar_shortcuts_unsupported, Toast.LENGTH_LONG).show()
    }
    var showApps by remember { mutableStateOf(false) }
    if (showApps) AppPickerDialog(
        onDismissRequest = { showApps = false },
        onPicked = { pkg, label ->
            showApps = false
            if (addAppToolbarShortcut(ctx, pkg, label)) onAdded()
            else Toast.makeText(ctx, ctx.getString(R.string.toolbar_shortcut_failed, label), Toast.LENGTH_LONG).show()
        }
    )
    run {
        val creators = remember { queryShortcutCreators(ctx) }
        ThreeButtonAlertDialog(
            onDismissRequest = onDismissRequest,
            onConfirmed = { },
            confirmButtonText = null,
            title = { Text(stringResource(R.string.toolbar_shortcuts_add)) },
            content = {
                LazyColumn {
                    item {
                        Text(
                            "Any installed app…",
                            modifier = Modifier.fillMaxWidth().clickable { showApps = true }.padding(vertical = 10.dp)
                        )
                    }
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                addBitwardenToolbarShortcut(ctx)
                                onAdded()
                            }.padding(vertical = 10.dp)
                        ) {
                            DrawableIcon(runCatching { ctx.packageManager.getApplicationIcon("com.x8bit.bitwarden") }.getOrNull())
                            Text("Bitwarden (send intent 1 / 2 / 3)", Modifier.padding(start = 12.dp))
                        }
                    }
                    items(creators) { info ->
                        val pm = ctx.packageManager
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                launcher.launch(Intent(Intent.ACTION_CREATE_SHORTCUT)
                                    .setClassName(info.activityInfo.packageName, info.activityInfo.name))
                            }.padding(vertical = 10.dp)
                        ) {
                            DrawableIcon(runCatching { info.loadIcon(pm) }.getOrNull())
                            // the activity label is often generic, so show the app name too
                            Text("${info.loadLabel(pm)} (${info.activityInfo.applicationInfo.loadLabel(pm)})", Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
        )
    }
}

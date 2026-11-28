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

/** Lets the user add a new shortcut key: the Bitwarden key or an app's CREATE_SHORTCUT activity. [onAdded] runs once a shortcut was saved. */
@Composable
fun AddToolbarShortcutDialog(onDismissRequest: () -> Unit, onAdded: () -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        if (addToolbarShortcutFromResult(ctx, result.data)) onAdded()
        else Toast.makeText(ctx, R.string.toolbar_shortcuts_unsupported, Toast.LENGTH_LONG).show()
    }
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
                            "Bitwarden (send intent 1 / 2 / 3)",
                            modifier = Modifier.fillMaxWidth().clickable {
                                addBitwardenToolbarShortcut(ctx)
                                onAdded()
                            }.padding(vertical = 10.dp)
                        )
                    }
                    items(creators) { info ->
                        val pm = ctx.packageManager
                        Text(
                            // the activity label is often generic, so show the app name too
                            "${info.loadLabel(pm)} (${info.activityInfo.applicationInfo.loadLabel(pm)})",
                            modifier = Modifier.fillMaxWidth().clickable {
                                launcher.launch(Intent(Intent.ACTION_CREATE_SHORTCUT)
                                    .setClassName(info.activityInfo.packageName, info.activityInfo.name))
                            }.padding(vertical = 10.dp)
                        )
                    }
                }
            },
        )
    }
}

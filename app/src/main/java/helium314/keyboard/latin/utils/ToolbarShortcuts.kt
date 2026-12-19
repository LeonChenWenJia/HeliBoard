// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.edit
import helium314.keyboard.latin.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A custom toolbar key. Each action is either an intent URI started as an activity, or "send:N" which broadcasts send-intent number N.
 * [intentUri] is the tap action; flick up / flick down actions are optional.
 */
data class ToolbarShortcut(val id: String, val label: String, val intentUri: String, val flickUp: String? = null, val flickDown: String? = null)

private const val LAUNCHPAD_PACKAGE = "com.devrinth.launchpad"
private const val BITWARDEN_PACKAGE = "com.x8bit.bitwarden"
/** Built-in shortcuts that always show in the toolbar and start an installed app. */
val launchpadShortcut = ToolbarShortcut("builtin_launchpad", "Launchpad Search", "")
private const val AUTHY_PACKAGE = "com.authy.authy"
private const val TASKLINER_PACKAGE = "com.taskliner.app"
/** Action prefix: launch the app of the given package in the ColorOS floating window. */
private const val FLOAT_PREFIX = "float:"
/** Bitwarden opens floating; flick down opens Authy floating. */
val bitwardenShortcut = ToolbarShortcut("builtin_bitwarden", "Bitwarden", FLOAT_PREFIX + BITWARDEN_PACKAGE, flickDown = FLOAT_PREFIX + AUTHY_PACKAGE)
/** Taskliner opens floating; flick down opens its quick capture sheet through the logseq://mobile/go/date-capture deep link. */
val tasklinerShortcut = ToolbarShortcut("builtin_taskliner", "Taskliner", FLOAT_PREFIX + TASKLINER_PACKAGE,
    flickDown = "intent:logseq://mobile/go/date-capture#Intent;action=android.intent.action.VIEW;package=$TASKLINER_PACKAGE;end")
private const val TEXTGRAB_PACKAGE = "com.arslan.textgrab"
private const val PLECO_PACKAGE = "com.pleco.chinesesystem"
/** TextGrab: tap runs its screen OCR (exported CaptureActivity, ASSIST action); flick down runs Pleco's Screen Reader (DoScreenReaderActivity; the DoScreenOCRActivity path only shows a demo text). */
val textGrabShortcut = ToolbarShortcut("builtin_textgrab", "TextGrab",
    "intent:#Intent;action=android.intent.action.ASSIST;component=$TEXTGRAB_PACKAGE/.CaptureActivity;end",
    flickDown = "intent:plecodoscreenreaderactivity://x#Intent;action=android.intent.action.VIEW;component=$PLECO_PACKAGE/.DoScreenReaderActivity;end")
val builtinShortcuts = listOf(launchpadShortcut, bitwardenShortcut, tasklinerShortcut, textGrabShortcut)

private fun builtinPackage(shortcut: ToolbarShortcut) = when (shortcut.id) {
    launchpadShortcut.id -> LAUNCHPAD_PACKAGE
    bitwardenShortcut.id -> BITWARDEN_PACKAGE
    tasklinerShortcut.id -> TASKLINER_PACKAGE
    textGrabShortcut.id -> TEXTGRAB_PACKAGE
    else -> null
}

private const val PREF_TOOLBAR_SHORTCUTS = "toolbar_shortcuts"

/** The built-in app shortcuts followed by the user's own ones. */
fun readToolbarShortcuts(prefs: SharedPreferences): List<ToolbarShortcut> = builtinShortcuts + readUserShortcuts(prefs)

fun isBuiltinShortcut(id: String) = builtinShortcuts.any { it.id == id }

/** App icon of a built-in shortcut, null if the app is not installed or the shortcut is not built-in. */
fun builtinShortcutIcon(context: Context, shortcut: ToolbarShortcut): Bitmap? =
    builtinPackage(shortcut)?.let { runCatching { context.packageManager.getApplicationIcon(it).toBitmap() }.getOrNull() }

private fun readUserShortcuts(prefs: SharedPreferences): List<ToolbarShortcut> = runCatching {
    val array = JSONArray(prefs.getString(PREF_TOOLBAR_SHORTCUTS, "[]"))
    (0 until array.length()).map {
        val o = array.getJSONObject(it)
        ToolbarShortcut(o.getString("id"), o.getString("label"), o.getString("intent"),
            o.optString("up").ifEmpty { null }, o.optString("down").ifEmpty { null })
    }
}.getOrDefault(emptyList())

private fun writeToolbarShortcuts(prefs: SharedPreferences, shortcuts: List<ToolbarShortcut>) {
    val array = JSONArray()
    shortcuts.forEach { array.put(JSONObject().put("id", it.id).put("label", it.label).put("intent", it.intentUri)
        .put("up", it.flickUp ?: "").put("down", it.flickDown ?: "")) }
    prefs.edit { putString(PREF_TOOLBAR_SHORTCUTS, array.toString()) }
}

private fun iconFile(context: Context, id: String) = File(File(context.filesDir, "shortcut_icons"), "$id.png")

/** Handles the result of a CREATE_SHORTCUT activity and saves the shortcut. Returns false if the result has no usable intent. */
fun addToolbarShortcutFromResult(context: Context, data: Intent?): Boolean {
    val intent = data?.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return false
    val label = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: intent.component?.packageName ?: "?"
    val id = System.currentTimeMillis().toString()
    val icon: Bitmap? = data.getParcelableExtra<Bitmap>(Intent.EXTRA_SHORTCUT_ICON) ?: run {
        val res = data.getParcelableExtra<Intent.ShortcutIconResource>(Intent.EXTRA_SHORTCUT_ICON_RESOURCE) ?: return@run null
        runCatching {
            val resources = context.packageManager.getResourcesForApplication(res.packageName)
            val d = resources.getDrawableForDensity(resources.getIdentifier(res.resourceName, null, null), 480, null)
            d?.toBitmap()
        }.getOrNull()
    }
    icon?.let {
        val file = iconFile(context, id)
        file.parentFile?.mkdirs()
        file.outputStream().use { out -> it.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }
    val prefs = context.prefs()
    writeToolbarShortcuts(prefs, readUserShortcuts(prefs) + ToolbarShortcut(id, label, intent.toUri(Intent.URI_INTENT_SCHEME)))
    addShortcutToolbarEntries(prefs, id)
    return true
}

/** Adds a Bitwarden key: tap broadcasts send-intent 1, flick down 2, flick up 3. A macro app must handle these broadcasts. */
fun addBitwardenToolbarShortcut(context: Context) {
    val id = System.currentTimeMillis().toString()
    val size = 96
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF175DDC.toInt() })
    val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; textSize = size * 0.6f; textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true
    }
    canvas.drawText("B", size / 2f, size / 2f - (text.ascent() + text.descent()) / 2f, text)
    val file = iconFile(context, id)
    file.parentFile?.mkdirs()
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val prefs = context.prefs()
    writeToolbarShortcuts(prefs, readUserShortcuts(prefs) + ToolbarShortcut(id, "Bitwarden", "send:1", flickUp = "send:3", flickDown = "send:2"))
    addShortcutToolbarEntries(prefs, id)
}

/** Adds a user shortcut that launches any installed app, using the app's own icon. Returns false if the app has no launch intent. */
fun addAppToolbarShortcut(context: Context, packageName: String, label: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    val id = System.currentTimeMillis().toString()
    runCatching {
        val file = iconFile(context, id)
        file.parentFile?.mkdirs()
        file.outputStream().use { context.packageManager.getApplicationIcon(packageName).toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    val prefs = context.prefs()
    writeToolbarShortcuts(prefs, readUserShortcuts(prefs) + ToolbarShortcut(id, label, intent.toUri(Intent.URI_INTENT_SCHEME)))
    addShortcutToolbarEntries(prefs, id)
    return true
}

fun removeToolbarShortcut(context: Context, id: String) {
    if (isBuiltinShortcut(id)) return
    val prefs = context.prefs()
    writeToolbarShortcuts(prefs, readUserShortcuts(prefs).filterNot { it.id == id })
    syncShortcutToolbarEntries(prefs) // drops the entries of the removed shortcut
    iconFile(context, id).delete()
}

/** Activities of installed apps that can create a shortcut. */
fun queryShortcutCreators(context: Context) =
    context.packageManager.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), PackageManager.MATCH_DEFAULT_ONLY)
        .sortedBy { it.loadLabel(context.packageManager).toString().lowercase() }

fun shortcutIconFile(context: Context, id: String) = iconFile(context, id)

fun createShortcutToolbarKey(context: Context, shortcut: ToolbarShortcut): ImageButton {
    val button = ImageButton(context, null, R.attr.suggestionWordStyle)
    button.scaleType = ImageView.ScaleType.CENTER
    button.tag = shortcut
    button.contentDescription = shortcut.label
    val file = iconFile(context, shortcut.id)
    builtinPackage(shortcut)?.let { pkg ->
        val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
        if (icon != null) {
            val size = context.resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) * 2 / 3
            button.setImageBitmap(Bitmap.createScaledBitmap(icon.toBitmap(), size, size, true))
            button.clearColorFilter() // keep the app's own colors
        } else button.setImageResource(R.drawable.ic_link) // not installed: generic icon
        return button
    }
    val bitmap = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    if (bitmap != null) {
        val size = context.resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) * 2 / 3
        button.setImageBitmap(Bitmap.createScaledBitmap(bitmap, size, size, true))
        // keep the app's own colors, so no tint
        button.clearColorFilter()
    }
    return button
}

fun launchToolbarShortcut(context: Context, shortcut: ToolbarShortcut, action: String = shortcut.intentUri) {
    try {
        if (action.startsWith("send:")) {
            IntentUtils.sendNumberedIntent(context, action.removePrefix("send:").toInt())
            return
        }
        if (action.startsWith(FLOAT_PREFIX)) {
            val pkg = action.removePrefix(FLOAT_PREFIX)
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (intent == null) toastFailed(context, shortcut) else launchFloating(context, intent)
            return
        }
        val pkg = builtinPackage(shortcut)
        val intent = if (action.isEmpty() && pkg != null)
            context.packageManager.getLaunchIntentForPackage(pkg)
        else Intent.parseUri(action, Intent.URI_INTENT_SCHEME)
        if (intent == null) { // app not installed
            toastFailed(context, shortcut)
            return
        }
        if (pkg == LAUNCHPAD_PACKAGE) helium314.keyboard.latin.LatinIME.keepWindowShownForLaunch()
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Log.w("ToolbarShortcuts", "could not start shortcut ${shortcut.label}", e)
        Toast.makeText(context, context.getString(R.string.toolbar_shortcut_failed, shortcut.label), Toast.LENGTH_SHORT).show()
    }
}

private fun toastFailed(context: Context, shortcut: ToolbarShortcut) =
    Toast.makeText(context, context.getString(R.string.toolbar_shortcut_failed, shortcut.label), Toast.LENGTH_SHORT).show()

/** Starts the activity in the ColorOS native floating window (windowing mode 100, OplusZoomWindowManager.WINDOWING_MODE_ZOOM). No permission needed. */
fun launchFloating(context: Context, intent: Intent) {
    val options = ActivityOptions.makeBasic().toBundle()
    options.putInt("android.activity.windowingMode", 100)
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
}

private fun Drawable.toBitmap(): Bitmap {
    if (this is BitmapDrawable && bitmap != null) return bitmap
    val w = intrinsicWidth.coerceAtLeast(1)
    val h = intrinsicHeight.coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, w, h)
    draw(canvas)
    return bitmap
}

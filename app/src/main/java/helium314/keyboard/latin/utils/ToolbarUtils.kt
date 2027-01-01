// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.content.Context
import android.content.SharedPreferences
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.content.edit
import androidx.core.view.forEach
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey.*
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.EnumMap
import java.util.Locale

fun createToolbarKey(context: Context, key: ToolbarKey): ImageButton {
    val button = ImageButton(context, null, R.attr.suggestionWordStyle)
    button.scaleType = ImageView.ScaleType.CENTER
    button.tag = key
    button.contentDescription = key.name.lowercase().getStringResourceOrName("", context)
    setToolbarButtonActivatedState(button)
    button.setImageDrawable(KeyboardIconsSet.instance.getNewDrawable(key.name, context))
    return button
}

fun setToolbarButtonsActivatedStateOnPrefChange(buttonsGroup: ViewGroup, key: String?) {
    // settings need to be updated when buttons change
    if (key != Settings.PREF_AUTO_CORRECTION
        && key != Settings.PREF_ALWAYS_INCOGNITO_MODE
        && key != GestureDataGatheringSettings.PREF_BACKGROUND_GATHERING_ENABLED
        && key != GestureDataGatheringSettings.PREF_BACKGROUND_DISABLED_BEFORE_TIME_MILLIS
        && key?.startsWith(Settings.PREF_ONE_HANDED_MODE_PREFIX) == false)
        return

    GlobalScope.launch {
        delay(10) // need to wait until SettingsValues are reloaded
        buttonsGroup.forEach { if (it is ImageButton) setToolbarButtonActivatedState(it) }
    }
}

private fun setToolbarButtonActivatedState(button: ImageButton) {
    button.isActivated = when (button.tag) {
        INCOGNITO -> button.context.prefs().getBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, Defaults.PREF_ALWAYS_INCOGNITO_MODE)
        ONE_HANDED -> Settings.getValues().mOneHandedModeEnabled
        SPLIT -> Settings.getValues().mIsSplitKeyboardEnabled
        AUTOCORRECT -> Settings.getValues().mAutoCorrectionEnabledPerUserSettings
        BACKGROUND_GATHERING -> useBackgroundGathering
        else -> true
    }
}

fun getCodeForToolbarKey(key: ToolbarKey) = Settings.getInstance().getCustomToolbarKeyCode(key) ?: getDefaultCodeForToolbarKey(key)

/** the key code of the toolbar key, ignoring any custom code */
fun getDefaultCodeForToolbarKey(key: ToolbarKey) = when (key) {
    VOICE -> KeyCode.VOICE_INPUT
    VOICE_NEW -> KeyCode.VOICE_INPUT_NEW
    CLIPBOARD -> KeyCode.CLIPBOARD
    NUMPAD -> KeyCode.NUMPAD
    DPAD -> KeyCode.DPAD
    UNDO -> KeyCode.UNDO
    REDO -> KeyCode.REDO
    SETTINGS -> KeyCode.SETTINGS
    SELECT_ALL -> KeyCode.CLIPBOARD_SELECT_ALL
    SELECT_WORD -> KeyCode.CLIPBOARD_SELECT_WORD
    COPY -> KeyCode.CLIPBOARD_COPY
    CUT -> KeyCode.CLIPBOARD_CUT
    PASTE -> KeyCode.CLIPBOARD_PASTE
    ONE_HANDED -> KeyCode.TOGGLE_ONE_HANDED_MODE
    INCOGNITO -> KeyCode.TOGGLE_INCOGNITO_MODE
    AUTOCORRECT -> KeyCode.TOGGLE_AUTOCORRECT
    CLEAR_CLIPBOARD -> KeyCode.CLIPBOARD_CLEAR_HISTORY
    CLOSE_HISTORY -> KeyCode.CLIPBOARD
    EMOJI -> KeyCode.EMOJI
    LEFT -> KeyCode.ARROW_LEFT
    RIGHT -> KeyCode.ARROW_RIGHT
    UP -> KeyCode.ARROW_UP
    DOWN -> KeyCode.ARROW_DOWN
    WORD_LEFT -> KeyCode.WORD_LEFT
    WORD_RIGHT -> KeyCode.WORD_RIGHT
    PAGE_UP -> KeyCode.PAGE_UP
    PAGE_DOWN -> KeyCode.PAGE_DOWN
    FULL_LEFT -> KeyCode.MOVE_START_OF_LINE
    FULL_RIGHT -> KeyCode.MOVE_END_OF_LINE
    PAGE_START -> KeyCode.MOVE_START_OF_PAGE
    PAGE_END -> KeyCode.MOVE_END_OF_PAGE
    SPLIT -> KeyCode.SPLIT_LAYOUT
    FLOATING -> KeyCode.TOGGLE_FLOATING_WINDOW
    BACKGROUND_GATHERING -> KeyCode.BACKGROUND_GATHERING
    DELETE_WORD -> KeyCode.DELETE_WORD
    COPY_ALL -> KeyCode.CLIPBOARD_COPY_ALL
    TAB -> KeyCode.TAB
    ESCAPE -> KeyCode.ESCAPE
    SHIFT_ENTER -> KeyCode.SHIFT_ENTER
    NEXT_FIELD -> KeyCode.ACTION_NEXT
    LANGUAGE_SWITCH -> KeyCode.LANGUAGE_SWITCH
    HIDE_KEYBOARD -> KeyCode.IME_HIDE_UI
    TIMESTAMP -> KeyCode.TIMESTAMP
    FLOATING_KEEP -> KeyCode.OPEN_FLOATING_KEEP
    BACK -> KeyCode.BACK
    CTRL -> KeyCode.CTRL
    ALT -> KeyCode.ALT
    META -> KeyCode.META
    FN -> KeyCode.FN
}

fun getCodeForToolbarKeyLongClick(key: ToolbarKey) = Settings.getInstance().getCustomToolbarLongpressCode(key) ?: when (key) {
    CLIPBOARD -> KeyCode.CLIPBOARD_PASTE
    UNDO -> KeyCode.REDO
    REDO -> KeyCode.UNDO
    SELECT_ALL -> KeyCode.CLIPBOARD_SELECT_WORD
    SELECT_WORD -> KeyCode.CLIPBOARD_SELECT_ALL
    COPY -> KeyCode.CLIPBOARD_CUT
    PASTE -> KeyCode.CLIPBOARD
    LEFT -> KeyCode.KEY_REPEAT
    RIGHT -> KeyCode.KEY_REPEAT
    UP -> KeyCode.KEY_REPEAT
    DOWN -> KeyCode.KEY_REPEAT
    WORD_LEFT -> KeyCode.KEY_REPEAT
    WORD_RIGHT -> KeyCode.KEY_REPEAT
    PAGE_UP -> KeyCode.MOVE_START_OF_PAGE
    PAGE_DOWN -> KeyCode.MOVE_END_OF_PAGE
    BACKGROUND_GATHERING -> KeyCode.BACKGROUND_GATHERING_TEMP_OFF
    else -> KeyCode.UNSPECIFIED
}

// names need to be aligned with resources strings (using lowercase of key.name)
enum class ToolbarKey {
    VOICE, CLIPBOARD, NUMPAD, DPAD, UNDO, REDO, SETTINGS, SELECT_ALL, SELECT_WORD, COPY, CUT, PASTE, ONE_HANDED, FLOATING, SPLIT,
    INCOGNITO, AUTOCORRECT, CLEAR_CLIPBOARD, CLOSE_HISTORY, EMOJI, LEFT, RIGHT, UP, DOWN, WORD_LEFT, WORD_RIGHT,
    PAGE_UP, PAGE_DOWN, FULL_LEFT, FULL_RIGHT, PAGE_START, PAGE_END, BACKGROUND_GATHERING,
    DELETE_WORD, COPY_ALL, TAB, ESCAPE, SHIFT_ENTER, NEXT_FIELD, LANGUAGE_SWITCH, HIDE_KEYBOARD, TIMESTAMP, BACK,
    CTRL, ALT, META, FN, FLOATING_KEEP, VOICE_NEW
}

enum class ToolbarMode {
    EXPANDABLE, TOOLBAR_KEYS, SUGGESTION_STRIP, HIDDEN,
}

val toolbarKeyStrings = entries.associateWithTo(EnumMap(ToolbarKey::class.java)) { it.toString().lowercase(Locale.US) }

val defaultToolbarPref by lazy {
    val default = listOf(SETTINGS, VOICE, VOICE_NEW, CLIPBOARD, UNDO, REDO, SELECT_WORD, COPY, PASTE, LEFT, RIGHT)
    val others = entries.filterNot { it in default || it == CLOSE_HISTORY }
    default.joinToString(Separators.ENTRY) { it.name + Separators.KV + true } + Separators.ENTRY +
            others.joinToString(Separators.ENTRY) { it.name + Separators.KV + false }
}

val defaultPinnedToolbarPref = entries.filterNot { it == CLOSE_HISTORY }.joinToString(Separators.ENTRY) {
    it.name + Separators.KV + (it == VOICE_NEW || it == VOICE)
}

val defaultClipboardToolbarPref by lazy {
    val default = listOf(CLEAR_CLIPBOARD, UP, DOWN, LEFT, RIGHT, UNDO, CUT, COPY, PASTE, SELECT_WORD, CLOSE_HISTORY)
    val others = entries.filterNot { it in default }
    default.joinToString(Separators.ENTRY) { it.name + Separators.KV + true } + Separators.ENTRY +
            others.joinToString(Separators.ENTRY) { it.name + Separators.KV + false }
}

/** add missing keys, typically because a new key has been added */
fun upgradeToolbarPrefs(prefs: SharedPreferences) {
    upgradeToolbarPref(prefs, Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref)
    upgradeToolbarPref(prefs, Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)
    upgradeToolbarPref(prefs, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, defaultClipboardToolbarPref)
    pinOldVoiceKeyOnce(prefs)
}

/** the old voice key is pinned by default now: pin it once for existing installs (unpinning later sticks) */
private fun pinOldVoiceKeyOnce(prefs: SharedPreferences) {
    val flag = "old_voice_key_pinned"
    if (prefs.getBoolean(flag, false)) return
    prefs.edit { putBoolean(flag, true) }
    val old = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, null) ?: return
    val new = old.replace(VOICE.name + Separators.KV + false, VOICE.name + Separators.KV + true)
    if (new != old) prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, new) }
}

private fun upgradeToolbarPref(prefs: SharedPreferences, pref: String, default: String) {
    if (!prefs.contains(pref)) return
    val list = prefs.getString(pref, default)!!.split(Separators.ENTRY).toMutableList()
    val splitDefault = defaultToolbarPref.split(Separators.ENTRY)
    splitDefault.forEach { entry ->
        val keyWithSeparator = entry.substringBefore(Separators.KV) + Separators.KV
        if (list.none { it.startsWith(keyWithSeparator) })
            // the new voice key is shown and pinned by default, also for existing installs
            list.add("$keyWithSeparator${keyWithSeparator == "${VOICE_NEW.name}${Separators.KV}" && pref != Settings.PREF_CLIPBOARD_TOOLBAR_KEYS}")
    }
    // likely not needed, but better prepare for possibility of key removal
    list.removeAll {
        if (it.startsWith(SHORTCUT_PREFIX)) return@removeAll false
        try {
            ToolbarKey.valueOf(it.substringBefore(Separators.KV))
            false
        } catch (_: IllegalArgumentException) {
            true
        }
    }
    prefs.edit { putString(pref, list.joinToString(Separators.ENTRY)) }
}

/** entries in the toolbar prefs for custom shortcut keys are named SHORTCUT_<id> */
const val SHORTCUT_PREFIX = "SHORTCUT_"

private val toolbarPrefsWithDefaults get() = listOf(
    Triple(Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref, true), // third: enabled by default for shortcuts that predate the lists
    Triple(Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref, false),
    Triple(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, defaultClipboardToolbarPref, false),
)

/**
 * Makes sure every custom shortcut has an entry in each toolbar pref, and removes entries of deleted shortcuts.
 * Shortcuts without entries (created before they were part of the lists) are enabled in the main toolbar only.
 */
fun syncShortcutToolbarEntries(prefs: SharedPreferences) {
    val ids = readToolbarShortcuts(prefs).map { it.id }.toSet()
    for ((pref, default, enabled) in toolbarPrefsWithDefaults) {
        val old = prefs.getString(pref, default)!!.split(Separators.ENTRY)
        val list = old.filter { !it.startsWith(SHORTCUT_PREFIX) || it.substringBefore(Separators.KV).removePrefix(SHORTCUT_PREFIX) in ids }.toMutableList()
        ids.forEach { id ->
            if (list.none { it.startsWith(SHORTCUT_PREFIX + id + Separators.KV) }) {
                // built-in keys are pinned by default (only while the entry is missing, so unpinning later sticks)
                val pinnedByDefault = isBuiltinShortcut(id) && pref == Settings.PREF_PINNED_TOOLBAR_KEYS
                val entry = SHORTCUT_PREFIX + id + Separators.KV + (enabled || pinnedByDefault)
                // built-in keys go first in the main toolbar so they are visible without scrolling
                if (isBuiltinShortcut(id) && pref == Settings.PREF_TOOLBAR_KEYS) list.add(0, entry) else list.add(entry)
            }
        }
        if (list != old) prefs.edit { putString(pref, list.joinToString(Separators.ENTRY)) }
    }
}

/** adds entries for a new shortcut: enabled in the main toolbar and pinned keys, disabled in the clipboard toolbar */
fun addShortcutToolbarEntries(prefs: SharedPreferences, id: String) {
    for ((pref, default, _) in toolbarPrefsWithDefaults) {
        val enabled = pref != Settings.PREF_CLIPBOARD_TOOLBAR_KEYS
        val value = prefs.getString(pref, default)!! + Separators.ENTRY + SHORTCUT_PREFIX + id + Separators.KV + enabled
        prefs.edit { putString(pref, value) }
    }
}

/** enabled keys of the main toolbar; each item is a [ToolbarKey] or a [ToolbarShortcut] */
fun getEnabledToolbarKeys(prefs: SharedPreferences) = getEnabledToolbarKeys(prefs, Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref)

fun getPinnedToolbarKeys(prefs: SharedPreferences) = getEnabledToolbarKeys(prefs, Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)

fun getEnabledClipboardToolbarKeys(prefs: SharedPreferences) = getEnabledToolbarKeys(prefs, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, defaultClipboardToolbarPref)

fun addPinnedKey(prefs: SharedPreferences, key: ToolbarKey) = addPinnedKey(prefs, key.name)

fun addPinnedKey(prefs: SharedPreferences, name: String) {
    // remove the existing version of this key and add the enabled one after the last currently enabled key
    val string = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)!!
    val keys = string.split(Separators.ENTRY).toMutableList()
    keys.removeAll { it.startsWith(name + Separators.KV) }
    val lastEnabledIndex = keys.indexOfLast { it.endsWith("true") }
    keys.add(lastEnabledIndex + 1, name + Separators.KV + "true")
    prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, keys.joinToString(Separators.ENTRY)) }
}

fun removePinnedKey(prefs: SharedPreferences, key: ToolbarKey) = removePinnedKey(prefs, key.name)

fun removePinnedKey(prefs: SharedPreferences, name: String) {
    // just set it to disabled
    val string = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, defaultPinnedToolbarPref)!!
    val result = string.split(Separators.ENTRY).joinToString(Separators.ENTRY) {
        if (it.startsWith(name + Separators.KV))
            name + Separators.KV + "false"
        else it
    }
    prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, result) }
}

private fun getEnabledToolbarKeys(prefs: SharedPreferences, pref: String, default: String): List<Any> {
    syncShortcutToolbarEntries(prefs)
    val shortcuts = readToolbarShortcuts(prefs).associateBy { it.id }
    val string = prefs.getString(pref, default)!!
    return string.split(Separators.ENTRY).mapNotNull {
        val split = it.split(Separators.KV)
        if (split.last() == "true") {
            if (split.first().startsWith(SHORTCUT_PREFIX)) shortcuts[split.first().removePrefix(SHORTCUT_PREFIX)]
            else try {
                ToolbarKey.valueOf(split.first())
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
    }
}

fun writeCustomKeyCodes(prefs: SharedPreferences, codes: EnumMap<ToolbarKey, Pair<Int?, Int?>>) {
    val string = codes.mapNotNull { entry -> entry.value?.let { "${entry.key.name},${it.first},${it.second}" } }.joinToString(";")
    prefs.edit { putString(Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, string) }
}

fun readCustomKeyCodes(prefs: SharedPreferences): EnumMap<ToolbarKey, Pair<Int?, Int?>> {
    val map = EnumMap<ToolbarKey, Pair<Int?, Int?>>(ToolbarKey::class.java)
    prefs.getString(Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, Defaults.PREF_TOOLBAR_CUSTOM_KEY_CODES)!!
        .split(";").forEach {
            runCatching {
                val s = it.split(",")
                map[ToolbarKey.valueOf(s[0])] = s[1].toIntOrNull() to s[2].toIntOrNull()
            }
        }
    return map
}

fun getCustomKeyCode(key: ToolbarKey, prefs: SharedPreferences): Int? {
    if (customToolbarKeyCodes == null)
        customToolbarKeyCodes = readCustomKeyCodes(prefs)
    return customToolbarKeyCodes!![key]?.first
}

fun getCustomLongpressKeyCode(key: ToolbarKey, prefs: SharedPreferences): Int? {
    if (customToolbarKeyCodes == null)
        customToolbarKeyCodes = readCustomKeyCodes(prefs)
    return customToolbarKeyCodes!![key]?.second
}

fun clearCustomToolbarKeyCodes() {
    customToolbarKeyCodes = null
}

fun onClickToolbarKey(view: View, onCodeInput: (Int) -> Unit) {
    AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
    val code = getCodeForToolbarKey(view.tag as ToolbarKey)
    if (code != KeyCode.UNSPECIFIED) {
        onCodeInput(code)
    }
}

fun onLongClickToolbarKey(view: View, onCodeInput: (Int, Boolean) -> Unit) {
    AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_LONG_PRESS)
    val longClickCode = getCodeForToolbarKeyLongClick(view.tag as ToolbarKey)
    if (longClickCode == KeyCode.KEY_REPEAT) {
        onClickToolbarKey(view) { onCodeInput(it, false) }
        repeatToolbarKey(view) { onClickToolbarKey(view) { onCodeInput(it, true) } }
    } else if (longClickCode != KeyCode.UNSPECIFIED) {
        showToolbarActionPopup(view, longClickCode)
        onCodeInput(longClickCode, false)
    }
}

/** shows a small bubble with the icon of the action above the toolbar key; nothing if the code has no toolbar icon */
fun showToolbarActionPopup(view: View, code: Int) {
    val toolbarKey = ToolbarKey.entries.firstOrNull { it != CLOSE_HISTORY && it != BACKGROUND_GATHERING && getDefaultCodeForToolbarKey(it) == code } ?: return
    val drawable = KeyboardIconsSet.instance.getNewDrawable(toolbarKey.name, view.context) ?: return
    if (view.windowToken == null) return
    val size = (view.height * 1.1f).toInt().coerceAtLeast(1)
    val image = ImageView(view.context).apply {
        setImageDrawable(drawable)
        setPadding(size / 6, size / 6, size / 6, size / 6)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xEE333333.toInt())
            cornerRadius = size / 4f
        }
    }
    val popup = android.widget.PopupWindow(image, size, size)
    popup.isTouchable = false
    popup.isFocusable = false
    runCatching { popup.showAsDropDown(view, (view.width - size) / 2, -(view.height + size)) }.onFailure { return }
    view.postDelayed({ if (popup.isShowing) popup.dismiss() }, 400)
}

private fun repeatToolbarKey(view: View, onClick: (view: View) -> Unit) {
    view.handler.postDelayed({
        if (view.isPressed) {
            onClick(view)
            repeatToolbarKey(view, onClick)
        }
    }, view.resources.getInteger(R.integer.config_key_repeat_interval).toLong())
}

private var customToolbarKeyCodes: EnumMap<ToolbarKey, Pair<Int?, Int?>>? = null

private const val PREF_TOOLBAR_FLICK_CODES = "toolbar_custom_flick_codes"

/** default flick (up, down) codes; saved codes override these */
val defaultFlickCodes: Map<ToolbarKey, Pair<Int?, Int?>> = mapOf(
    COPY to (KeyCode.CLIPBOARD_CUT to KeyCode.CLIPBOARD_PASTE),
    CLIPBOARD to (KeyCode.REDO to KeyCode.UNDO),
    VOICE to (null to KeyCode.OPEN_FLOATING_KEEP),
    VOICE_NEW to (null to KeyCode.VOICE_INPUT_NEW_SHORT), // flick down: short voice typing (the old system voice input is the separate VOICE key)
)

/** flick up / flick down codes per toolbar key, stored as "KEY,up,down;KEY,up,down" */
fun readFlickCodes(prefs: SharedPreferences): EnumMap<ToolbarKey, Pair<Int?, Int?>> {
    val map = EnumMap<ToolbarKey, Pair<Int?, Int?>>(ToolbarKey::class.java)
    map.putAll(defaultFlickCodes)
    prefs.getString(PREF_TOOLBAR_FLICK_CODES, "")!!.split(";").forEach {
        runCatching {
            val s = it.split(",")
            map[ToolbarKey.valueOf(s[0])] = s[1].toIntOrNull() to s[2].toIntOrNull()
        }
    }
    return map
}

fun writeFlickCodes(prefs: SharedPreferences, codes: EnumMap<ToolbarKey, Pair<Int?, Int?>>) {
    val string = codes.entries.joinToString(";") { "${it.key.name},${it.value.first ?: ""},${it.value.second ?: ""}" }
    prefs.edit { putString(PREF_TOOLBAR_FLICK_CODES, string) }
}

fun clearFlickCodes(prefs: SharedPreferences) = prefs.edit { remove(PREF_TOOLBAR_FLICK_CODES) }

/**
 * Touch listener for toolbar keys: a vertical flick runs the key's flick up / flick down code.
 * Only active with flick typing on. A flick cancels the long press and the click.
 */
class ToolbarFlickListener(private val onCodeInput: (Int) -> Unit) : View.OnTouchListener {
    private var downX = 0f
    private var downY = 0f
    private var flicked = false

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; flicked = false }
            MotionEvent.ACTION_MOVE -> if (!flicked && Settings.getValues().mFlickTyping) {
                val dx = event.x - downX
                val dy = event.y - downY
                val threshold = Settings.getValues().mFlickThreshold * minOf(view.width, view.height)
                if (Math.abs(dy) >= threshold && Math.abs(dy) > Math.abs(dx)) {
                    val key = view.tag as? ToolbarKey ?: return false
                    val codes = readFlickCodes(view.context.prefs())[key] ?: return false
                    val code = (if (dy < 0) codes.first else codes.second) ?: return false
                    flicked = true
                    view.cancelLongPress()
                    view.isPressed = false
                    AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
                    showToolbarActionPopup(view, code)
                    onCodeInput(code)
                }
            }
        }
        return flicked // swallow the rest of a flick so it does not click
    }
}

/** Like [ToolbarFlickListener], for custom shortcut keys: flick up / down run the shortcut's flick actions. */
class ShortcutFlickListener(private val shortcut: ToolbarShortcut) : View.OnTouchListener {
    private var downX = 0f
    private var downY = 0f
    private var flicked = false

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; flicked = false }
            MotionEvent.ACTION_MOVE -> if (!flicked && Settings.getValues().mFlickTyping) {
                val dx = event.x - downX
                val dy = event.y - downY
                val threshold = Settings.getValues().mFlickThreshold * minOf(view.width, view.height)
                if (Math.abs(dy) >= threshold && Math.abs(dy) > Math.abs(dx)) {
                    val action = (if (dy < 0) shortcut.flickUp else shortcut.flickDown) ?: return false
                    flicked = true
                    view.cancelLongPress()
                    view.isPressed = false
                    AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
                    launchToolbarShortcut(view.context, shortcut, action)
                }
            }
        }
        return flicked
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.Context
import android.content.Intent
import android.util.Patterns
import android.view.View
import android.widget.PopupMenu
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log

/**
 * Popup menus for the clipboard history. We use a plain [PopupMenu] anchored on the touched view,
 * as it works inside the IME window without needing a separate activity or dialog token.
 */
object ClipboardMenus {
    private const val TAG = "ClipboardMenus"

    fun firstUrl(text: String?): String? {
        if (text.isNullOrEmpty()) return null
        val m = Patterns.WEB_URL.matcher(text)
        return if (m.find()) m.group() else null
    }

    fun toSingleLine(text: String) = text.trim().replace(Regex("\\s+"), " ")

    /** long-press menu of a single entry */
    fun showEntryMenu(
        context: Context,
        anchor: View,
        entry: ClipboardHistoryEntry,
        manager: ClipboardHistoryManager,
        pasteText: (String) -> Unit,
    ) {
        val menu = PopupMenu(context, anchor)
        val text = entry.text.takeIf { entry.filename == null }
        val url = firstUrl(text)
        var order = 0
        val pin = menu.menu.add(0, 0, order++, if (entry.isPinned) R.string.clipboard_action_unpin else R.string.clipboard_action_pin)
        val plain = if (text != null && toSingleLine(text) != text)
            menu.menu.add(0, 1, order++, R.string.clipboard_action_paste_single_line) else null
        val urlItem = if (url != null && url != text?.trim())
            menu.menu.add(0, 2, order++, R.string.clipboard_action_paste_url) else null
        val share = menu.menu.add(0, 3, order++, R.string.clipboard_action_share)
        val delete = menu.menu.add(0, 4, order, R.string.clipboard_action_delete)
        menu.setOnMenuItemClickListener {
            when (it) {
                pin -> manager.toggleClipPinned(entry.id)
                plain -> pasteText(toSingleLine(text!!))
                urlItem -> pasteText(url!!)
                share -> share(context, entry)
                delete -> manager.deleteEntry(entry.id)
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        menu.show()
    }

    /** menu of the clear toolbar key, selecting an entry acts as confirmation */
    fun showClearMenu(context: Context, anchor: View, manager: ClipboardHistoryManager, clearAll: () -> Unit) {
        val menu = PopupMenu(context, anchor)
        val minute = 60_000L
        val ranges = listOf(
            R.string.clipboard_clear_last_5_minutes to 5 * minute,
            R.string.clipboard_clear_last_15_minutes to 15 * minute,
            R.string.clipboard_clear_last_hour to 60 * minute,
            R.string.clipboard_clear_last_day to 24 * 60 * minute,
        )
        ranges.forEachIndexed { i, (title, _) -> menu.menu.add(0, i, i, title) }
        menu.menu.add(0, ranges.size, ranges.size, R.string.clipboard_clear_all)
        menu.setOnMenuItemClickListener {
            if (it.itemId == ranges.size) clearAll()
            else manager.deleteNewerThan(ranges[it.itemId].second)
            true
        }
        menu.show()
    }

    private fun share(context: Context, entry: ClipboardHistoryEntry) {
        val send = Intent(Intent.ACTION_SEND)
        if (entry.filename != null) {
            val uri = entry.getContentUri(context) ?: return
            send.type = entry.mimeTypes?.firstOrNull() ?: "*/*"
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            send.type = "text/plain"
            send.putExtra(Intent.EXTRA_TEXT, entry.text)
        }
        val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (e: Exception) {
            Log.w(TAG, "can't share clip", e)
        }
    }
}

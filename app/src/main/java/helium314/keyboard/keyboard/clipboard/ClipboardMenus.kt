// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.text.format.Formatter
import android.util.Patterns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import helium314.keyboard.latin.ClipType
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import java.io.File
import java.text.DateFormat
import java.util.Date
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
        showDetails: () -> Unit,
        pasteSequentially: () -> Unit,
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
        val rename = menu.menu.add(0, 5, order++, R.string.clipboard_action_rename)
        val edit = if (text != null) menu.menu.add(0, 6, order++, R.string.clipboard_action_edit) else null
        val ocr = entry.ocrText?.takeIf { it.isNotEmpty() && entry.filename != null }
            ?.let { menu.menu.add(0, 9, order++, R.string.clipboard_action_paste_image_text) }
        val moveUp = if (entry.isPinned && manager.canMovePinned(entry.id, true))
            menu.menu.add(0, 10, order++, R.string.clipboard_action_move_up) else null
        val moveDown = if (entry.isPinned && manager.canMovePinned(entry.id, false))
            menu.menu.add(0, 11, order++, R.string.clipboard_action_move_down) else null
        val details = menu.menu.add(0, 7, order++, R.string.clipboard_action_details)
        val sequence = menu.menu.add(0, 8, order++, R.string.clipboard_action_paste_sequentially)
        val share = menu.menu.add(0, 3, order++, R.string.clipboard_action_share)
        val delete = menu.menu.add(0, 4, order, R.string.clipboard_action_delete)
        menu.setOnMenuItemClickListener {
            when (it) {
                pin -> manager.toggleClipPinned(entry.id)
                plain -> pasteText(toSingleLine(text!!))
                urlItem -> pasteText(url!!)
                rename -> ClipboardInputActivity.launch(context, ClipboardInputActivity.MODE_RENAME, entry.id)
                edit -> ClipboardInputActivity.launch(context, ClipboardInputActivity.MODE_EDIT, entry.id)
                ocr -> pasteText(entry.ocrText!!)
                moveUp -> manager.movePinned(entry.id, true)
                moveDown -> manager.movePinned(entry.id, false)
                details -> showDetails()
                sequence -> pasteSequentially()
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

    /** card with the full content and some metadata of the entry, shown as popup window in the IME window */
    fun showDetails(context: Context, anchor: View, entry: ClipboardHistoryEntry) {
        val colors = Settings.getValues().mColors
        val dp = context.resources.displayMetrics.density
        val pad = (12 * dp).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(colors.get(ColorType.MAIN_BACKGROUND))
        }
        fun line(s: String) = TextView(context).apply {
            text = s
            textSize = 13f
            setTextColor(colors.get(ColorType.KEY_TEXT))
        }
        entry.title?.let { content.addView(line(context.getString(R.string.clipboard_detail_title, it))) }
        val file = entry.filename?.let { File(ClipboardDao.clipFilesDir, it) }
        if (file != null && entry.type == ClipType.IMAGE) {
            val opt = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(file.absolutePath, opt)?.let {
                content.addView(ImageView(context).apply {
                    setImageBitmap(it)
                    adjustViewBounds = true
                    maxHeight = (200 * dp).toInt()
                })
            }
        }
        entry.text?.takeIf { entry.filename == null }?.let {
            content.addView(ScrollView(context).apply {
                addView(line(it.take(5000)).apply { textSize = 15f; setTextIsSelectable(false) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        entry.ocrText?.takeIf { it.isNotEmpty() }?.let {
            content.addView(line(context.getString(R.string.clipboard_detail_image_text)).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
            content.addView(ScrollView(context).apply { addView(line(it.take(1000))) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (120 * dp).toInt()))
        }
        content.addView(line(context.getString(R.string.clipboard_detail_type, entry.type.name.lowercase())))
        content.addView(line(context.getString(R.string.clipboard_detail_copied,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.timeStamp)))))
        if (file != null) {
            content.addView(line(context.getString(R.string.clipboard_detail_size, Formatter.formatShortFileSize(context, file.length()))))
            entry.mimeTypes?.firstOrNull()?.let { content.addView(line(context.getString(R.string.clipboard_detail_mime, it))) }
        } else entry.text?.let {
            content.addView(line(context.getString(R.string.clipboard_detail_size, Formatter.formatShortFileSize(context, it.toByteArray().size.toLong()))))
            content.addView(line(context.getString(R.string.clipboard_detail_counts, it.length, it.trim().split(Regex("\\s+")).count { w -> w.isNotEmpty() })))
        }
        val width = (anchor.rootView.width * 0.9f).toInt()
        PopupWindow(content, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(colors.get(ColorType.MAIN_BACKGROUND)))
            elevation = 8 * dp
            showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
        }
    }
}

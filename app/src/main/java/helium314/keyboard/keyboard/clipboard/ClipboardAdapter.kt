// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.latin.ClipType
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

class ClipboardAdapter(
       val clipboardLayoutParams: ClipboardLayoutParams,
       val keyEventListener: OnKeyEventListener
) : RecyclerView.Adapter<ClipboardAdapter.ViewHolder>() {

    var clipboardHistoryManager: ClipboardHistoryManager? = null

    var pinnedIconResId = 0
    var itemBackgroundId = 0
    var itemTypeFace: Typeface? = null
    var itemTextColor = 0
    var itemTextSize = 0f

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.clipboard_entry_key, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.setContent(getItem(position))
    }

    /** null if no filter is active, otherwise the entries to show (positions of the dao don't apply then) */
    private var filtered: MutableList<ClipboardHistoryEntry>? = null
    var typeFilter: ClipType? = null
        private set
    var query = ""
        private set
    val isFiltering get() = typeFilter != null || query.isNotEmpty()

    fun setFilter(type: ClipType?, query: String) {
        typeFilter = type
        this.query = query.trim()
        refreshFilter()
    }

    /** recomputes the filtered list, and tells the RecyclerView everything may have changed */
    fun refreshFilter() {
        val tokens = query.lowercase().split(' ').filter { it.isNotEmpty() }
        filtered = if (!isFiltering) null else clipboardHistoryManager?.getAllEntries()?.filter { entry ->
            (typeFilter == null || entry.type == typeFilter)
                && entry.matches(tokens)
        }?.toMutableList()
        notifyDataSetChanged()
    }

    private fun getItem(position: Int) = filtered?.getOrNull(position) ?: if (filtered != null) null else clipboardHistoryManager?.getHistoryEntry(position)

    override fun getItemCount() = filtered?.size ?: clipboardHistoryManager?.getHistorySize() ?: 0

    /** removes the entry at [position] (which may be a filtered position) from the data, the RecyclerView is notified by the caller */
    fun removeAt(position: Int) {
        val entry = getItem(position) ?: return
        if (entry.isPinned) return
        filtered?.removeAt(position)
        clipboardHistoryManager?.removeEntryById(entry.id)
    }

    fun canRemove(position: Int) = getItem(position)?.isPinned == false

    inner class ViewHolder(
            view: View
    ) : RecyclerView.ViewHolder(view), View.OnClickListener, View.OnTouchListener, View.OnLongClickListener {

        private val pinnedIconView: ImageView
        private val contentTextView: TextView
        private val contentImageView: ImageView

        init {
            view.apply {
                setOnClickListener(this@ViewHolder)
                setOnTouchListener(this@ViewHolder)
                setOnLongClickListener(this@ViewHolder)
                setBackgroundResource(itemBackgroundId)
                isHapticFeedbackEnabled = false
            }
            Settings.getValues().mColors.setBackground(view, ColorType.KEY_BACKGROUND)
            pinnedIconView = view.findViewById<ImageView>(R.id.clipboard_entry_pinned_icon).apply {
                visibility = View.GONE
                setImageResource(pinnedIconResId)
            }
            contentTextView = view.findViewById<TextView>(R.id.clipboard_entry_text_content).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
            }
            contentImageView = view.findViewById(R.id.clipboard_entry_image_content)
            clipboardLayoutParams.setItemProperties(view)
            val colors = Settings.getValues().mColors
            colors.setColor(pinnedIconView, ColorType.CLIPBOARD_PIN)
        }

        fun setContent(historyEntry: ClipboardHistoryEntry?) {
            if (historyEntry == null) return
            itemView.tag = historyEntry.id
            if (historyEntry.filename != null) {
                historyEntry.setImageAndDescription(contentImageView, contentTextView)
            } else {
                contentTextView.text = displayText(historyEntry)
            }
            pinnedIconView.visibility = if (historyEntry.isPinned) View.VISIBLE else View.GONE
            contentImageView.visibility = if (historyEntry.filename != null) View.VISIBLE else View.GONE
            contentTextView.visibility = if (contentTextView.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        // truncate displayed text for performance reasons, a title is shown in bold above the content
        private fun displayText(entry: ClipboardHistoryEntry): CharSequence {
            val title = entry.title ?: return entry.text?.take(1000) ?: ""
            val content = entry.text?.take(300) ?: ""
            return SpannableStringBuilder(title).apply {
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append('\n').append(content)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                keyEventListener.onKeyDown(view.tag as Long)
            }
            return false
        }

        override fun onClick(view: View) {
            keyEventListener.onKeyUp(view.tag as Long)
        }

        override fun onLongClick(view: View): Boolean {
            if (keyEventListener.onKeyLongPress(view.tag as Long, view)) return true
            clipboardHistoryManager?.toggleClipPinned(view.tag as Long)
            return true
        }
    }
}

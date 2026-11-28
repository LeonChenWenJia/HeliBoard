// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PointerTracker
import helium314.keyboard.keyboard.internal.KeyDrawParams
import helium314.keyboard.keyboard.internal.KeyVisualAttributes
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.ClipType
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.ToolbarShortcut
import helium314.keyboard.latin.utils.ShortcutFlickListener
import helium314.keyboard.latin.utils.createShortcutToolbarKey
import helium314.keyboard.latin.utils.launchToolbarShortcut
import helium314.keyboard.latin.utils.createToolbarKey
import helium314.keyboard.latin.utils.getEnabledClipboardToolbarKeys
import helium314.keyboard.latin.utils.onClickToolbarKey
import helium314.keyboard.latin.utils.onLongClickToolbarKey
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.setToolbarButtonsActivatedStateOnPrefChange

@SuppressLint("CustomViewStyleable")
class ClipboardHistoryView @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet?,
        defStyle: Int = R.attr.clipboardHistoryViewStyle
) : LinearLayout(context, attrs, defStyle), View.OnClickListener,
    ClipboardDao.Listener, OnKeyEventListener,
    View.OnLongClickListener, SharedPreferences.OnSharedPreferenceChangeListener {

    private val clipboardLayoutParams = ClipboardLayoutParams(context)
    private val pinIconId: Int
    private val keyBackgroundId: Int

    private lateinit var clipboardRecyclerView: ClipboardHistoryRecyclerView
    private lateinit var placeholderView: TextView
    private val toolbarKeys = mutableListOf<ImageButton>()
    private lateinit var clipboardAdapter: ClipboardAdapter
    private lateinit var filterRow: LinearLayout
    private var textColor = 0

    // paste sequentially: entries still to paste, in the order they were copied
    private var sequence = ArrayDeque<Long>()
    private var sequenceDeadline = 0L

    lateinit var keyboardActionListener: KeyboardActionListener
    private lateinit var clipboardHistoryManager: ClipboardHistoryManager

    init {
        val clipboardViewAttr = context.obtainStyledAttributes(attrs,
                R.styleable.ClipboardHistoryView, defStyle, R.style.ClipboardHistoryView)
        pinIconId = clipboardViewAttr.getResourceId(R.styleable.ClipboardHistoryView_iconPinnedClip, 0)
        clipboardViewAttr.recycle()
        @SuppressLint("UseKtx") // suggestion does not work
        val keyboardViewAttr = context.obtainStyledAttributes(attrs, R.styleable.KeyboardView, defStyle, R.style.KeyboardView)
        keyBackgroundId = keyboardViewAttr.getResourceId(R.styleable.KeyboardView_keyBackground, 0)
        keyboardViewAttr.recycle()
        fitsSystemWindows = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val res = context.resources
        // The main keyboard expands to the entire this {@link KeyboardView}.
        val width = ResourceUtils.getKeyboardWidth(context, Settings.getValues()) + paddingLeft + paddingRight
        val height = ResourceUtils.getSecondaryKeyboardHeight(res, Settings.getValues()) + paddingTop + paddingBottom
        setMeasuredDimension(width, height)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initialize() { // needs to be delayed for access to ClipboardStrip, which is not a child of this view
        if (this::clipboardAdapter.isInitialized) return
        val colors = Settings.getValues().mColors
        clipboardAdapter = ClipboardAdapter(clipboardLayoutParams, this).apply {
            itemBackgroundId = keyBackgroundId
            pinnedIconResId = pinIconId
        }
        filterRow = findViewById(R.id.clipboard_filter_row)
        placeholderView = findViewById(R.id.clipboard_empty_view)
        clipboardRecyclerView = findViewById<ClipboardHistoryRecyclerView>(R.id.clipboard_list).apply {
            val colCount = resources.getInteger(R.integer.config_clipboard_keyboard_col_count)
            layoutManager = StaggeredGridLayoutManager(colCount, StaggeredGridLayoutManager.VERTICAL)
            @Suppress("deprecation") // "no cache" should be fine according to warning in https://developer.android.com/reference/android/view/ViewGroup#setPersistentDrawingCache(int)
            persistentDrawingCache = PERSISTENT_NO_CACHE
            clipboardLayoutParams.setListProperties(this)
            placeholderView = this@ClipboardHistoryView.placeholderView
        }
        val clipboardStrip = KeyboardSwitcher.getInstance().clipboardStrip!!
        getEnabledClipboardToolbarKeys(context.prefs()).forEach {
            val key = if (it is ToolbarShortcut) createShortcutToolbarKey(context, it)
                else createToolbarKey(context, it as? ToolbarKey ?: return@forEach)
            if (it is ToolbarShortcut && (it.flickUp != null || it.flickDown != null)) key.setOnTouchListener(ShortcutFlickListener(it))
            clipboardStrip.addView(key)
            key.setOnClickListener(this@ClipboardHistoryView)
            key.setOnLongClickListener(this@ClipboardHistoryView)
            if (it !is ToolbarShortcut) colors.setColor(key, ColorType.TOOL_BAR_KEY) // shortcut icons keep their own colors
            colors.setBackground(key, ColorType.STRIP_BACKGROUND)
            toolbarKeys.add(key)
        }
    }

    private fun setupClipKey(params: KeyDrawParams) {
        clipboardAdapter.apply {
            itemBackgroundId = keyBackgroundId
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
            itemTextSize = params.mLabelSize.toFloat()
        }
    }

    private fun setupToolbarKeys() {
        // set layout params
        val toolbarKeyLayoutParams = LayoutParams(resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_edge_key_width), LayoutParams.MATCH_PARENT)
        toolbarKeys.forEach { it.layoutParams = toolbarKeyLayoutParams }
    }

    private fun setupBottomRowKeyboard(editorInfo: EditorInfo, listener: KeyboardActionListener) {
        val keyboardView = findViewById<MainKeyboardView>(R.id.bottom_row_keyboard)
        keyboardView.setKeyboardActionListener(listener)
        PointerTracker.switchTo(keyboardView)
        val kls = KeyboardLayoutSet.Builder.buildEmojiClipBottomRow(context, editorInfo)
        val keyboard = kls.getKeyboard(KeyboardElement.CLIPBOARD_BOTTOM_ROW)
        keyboardView.setKeyboard(keyboard)
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (!enabled) return
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startClipboardHistory(
            historyManager: ClipboardHistoryManager,
            keyVisualAttr: KeyVisualAttributes?,
            editorInfo: EditorInfo,
            keyboardActionListener: KeyboardActionListener
    ) {
        clipboardHistoryManager = historyManager
        initialize()
        setupToolbarKeys()
        historyManager.prepareClipboardHistory()
        historyManager.setHistoryChangeListener(this)
        clipboardAdapter.clipboardHistoryManager = historyManager

        val params = KeyDrawParams()
        params.updateParams(clipboardLayoutParams.bottomRowKeyboardHeight, keyVisualAttr)
        val settings = Settings.getInstance()
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }
        setupClipKey(params)
        setupBottomRowKeyboard(editorInfo, keyboardActionListener)

        placeholderView.apply {
            KeyboardTypeface.applyToTextView(this)
            setTextColor(params.mTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, params.mLabelSize.toFloat() * 2)
        }
        clipboardRecyclerView.apply {
            adapter = clipboardAdapter
            val keyboardWidth = ResourceUtils.getKeyboardWidth(context, settings.current)
            layoutParams.width = keyboardWidth
            // new ClipboardLayoutParams means ClipboardAdapter has wrong gaps, but that's ok (only relevant when resizing floating keyboard)
            ClipboardLayoutParams(context).setListProperties(this)

            // set side padding
            val keyboardAttr = context.obtainStyledAttributes(
                null, R.styleable.Keyboard, R.attr.keyboardStyle, R.style.Keyboard)
            val leftPadding = (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardLeftPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            val rightPadding =  (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardRightPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            keyboardAttr.recycle()
            setPadding(leftPadding, paddingTop, rightPadding, paddingBottom)
        }

        textColor = params.mTextColor
        // keep the filter when coming back from the search activity, otherwise start unfiltered
        val keep = ClipboardInputActivity.returned
        ClipboardInputActivity.returned = false
        val query = ClipboardInputActivity.pendingQuery ?: if (keep) clipboardAdapter.query else ""
        ClipboardInputActivity.pendingQuery = null
        clipboardAdapter.setFilter(if (keep) clipboardAdapter.typeFilter else null, query)
        ClipboardInputActivity.currentQuery = query
        updateFilterRow()
        ClipboardInputActivity.pendingPasteId?.let {
            ClipboardInputActivity.pendingPasteId = null
            post { pasteEntry(it) }
        }

        // absurd workaround so Android sets the correct color from stateList (depending on "activated")
        toolbarKeys.forEach { it.isEnabled = false; it.isEnabled = true }
    }

    fun stopClipboardHistory() {
        if (!this::clipboardAdapter.isInitialized) return
        clipboardRecyclerView.adapter = null
        clipboardHistoryManager.setHistoryChangeListener(null)
        clipboardAdapter.clipboardHistoryManager = null
    }

    override fun onClick(view: View) {
        (view.tag as? ToolbarShortcut)?.let { launchToolbarShortcut(context, it); return }
        if (view.tag == ToolbarKey.CLEAR_CLIPBOARD) {
            ClipboardMenus.showClearMenu(context, view, clipboardHistoryManager) {
                keyboardActionListener.onCodeInput(KeyCode.CLIPBOARD_CLEAR_HISTORY, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
            }
            return
        }
        if (view.tag is ToolbarKey) {
            onClickToolbarKey(view) {
                keyboardActionListener.onCodeInput(it, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (view.tag is ToolbarShortcut) return true
        if (view.tag is ToolbarKey) {
            onLongClickToolbarKey(view) { code, isRepeat ->
                keyboardActionListener.onCodeInput(code, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, isRepeat)
            }
            return true
        }
        return false
    }

    override fun onKeyDown(clipId: Long) {
        keyboardActionListener.onPressKey(KeyCode.NOT_SPECIFIED, 0, 1, HapticEvent.KEY_PRESS)
    }

    override fun onKeyUp(clipId: Long) = pasteEntry(clipId)

    private fun pasteEntry(clipId: Long) {
        val clipContent = clipboardHistoryManager.getHistoryEntryContent(clipId) ?: return
        if (clipContent.filename != null) keyboardActionListener.onContent(clipContent.getContentInfo(context))
        else keyboardActionListener.onTextInput(clipContent.text)
        afterPaste(clipId)
    }

    private fun startSequence(entry: ClipboardHistoryEntry) {
        val all = clipboardHistoryManager.getAllEntries()
        // oldest first, beginning with the selected entry
        sequence = ArrayDeque(all.filter { it.timeStamp >= entry.timeStamp }.sortedBy { it.timeStamp }.map { it.id })
        pasteNextInSequence()
    }

    private fun pasteNextInSequence() {
        if (System.currentTimeMillis() > sequenceDeadline && sequenceDeadline != 0L) sequence.clear() // timed out
        val id = sequence.removeFirstOrNull()
        sequenceDeadline = if (sequence.isEmpty()) 0L else System.currentTimeMillis() + SEQUENCE_TIMEOUT
        if (id != null) pasteEntry(id)
        updateFilterRow()
    }

    private fun updateFilterRow() {
        if (!::filterRow.isInitialized) return
        filterRow.removeAllViews()
        val dp = resources.displayMetrics.density
        val colors = Settings.getValues().mColors
        fun chip(label: String, selected: Boolean, onClick: () -> Unit) {
            val chip = TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(textColor)
                gravity = android.view.Gravity.CENTER
                setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 14 * dp
                    setColor(colors.get(ColorType.KEY_BACKGROUND))
                    if (selected) setStroke((2 * dp).toInt(), textColor)
                }
                setOnClickListener { onClick() }
            }
            filterRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, (28 * dp).toInt()).apply {
                topMargin = (3 * dp).toInt(); bottomMargin = (3 * dp).toInt(); marginStart = (4 * dp).toInt()
            })
        }
        val query = clipboardAdapter.query
        chip(if (query.isEmpty()) context.getString(R.string.clipboard_search) else "\"$query\" ✕", query.isNotEmpty()) {
            if (query.isEmpty()) ClipboardInputActivity.launch(context, ClipboardInputActivity.MODE_SEARCH)
            else applyFilter(clipboardAdapter.typeFilter, "")
        }
        if (sequence.isNotEmpty() && System.currentTimeMillis() < sequenceDeadline)
            chip(context.getString(R.string.clipboard_sequence_next, sequence.size), true) { pasteNextInSequence() }
        val counts = clipboardHistoryManager.getAllEntries().groupingBy { it.type }.eachCount()
        val types = ClipType.entries.filter { counts[it] != null }
        if (types.size > 1) {
            chip(context.getString(R.string.clipboard_filter_all), clipboardAdapter.typeFilter == null) { applyFilter(null, clipboardAdapter.query) }
            types.forEach { type ->
                chip(context.getString(typeLabel(type)), clipboardAdapter.typeFilter == type) {
                    applyFilter(if (clipboardAdapter.typeFilter == type) null else type, clipboardAdapter.query)
                }
            }
        }
    }

    private fun typeLabel(type: ClipType) = when (type) {
        ClipType.TEXT -> R.string.clipboard_filter_text
        ClipType.URL -> R.string.clipboard_filter_url
        ClipType.EMAIL -> R.string.clipboard_filter_email
        ClipType.COLOR -> R.string.clipboard_filter_color
        ClipType.IMAGE -> R.string.clipboard_filter_image
        ClipType.FILE -> R.string.clipboard_filter_file
    }

    private fun applyFilter(type: ClipType?, query: String) {
        clipboardAdapter.setFilter(type, query)
        ClipboardInputActivity.currentQuery = query
        updateFilterRow()
    }

    private fun afterPaste(clipId: Long) {
        keyboardActionListener.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
        if (Settings.getValues().mClipboardMoveToTopOnPaste)
            clipboardHistoryManager.bumpEntry(clipId)
        if (Settings.getValues().mAlphaAfterClipHistoryEntry)
            keyboardActionListener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    override fun onKeyLongPress(clipId: Long, view: View): Boolean {
        val entry = clipboardHistoryManager.getHistoryEntryContent(clipId) ?: return false
        ClipboardMenus.showEntryMenu(context, view, entry, clipboardHistoryManager, pasteText = {
            keyboardActionListener.onTextInput(it)
            afterPaste(clipId)
        }, showDetails = { ClipboardMenus.showDetails(context, view, entry) }, pasteSequentially = { startSequence(entry) })
        return true
    }

    // positions given by the dao are positions in the complete list, so with an active filter we need to rebuild the list
    override fun onClipsChanged() {
        if (clipboardAdapter.isFiltering) clipboardAdapter.refreshFilter() else clipboardAdapter.notifyDataSetChanged()
        updateFilterRow()
    }

    override fun onClipInserted(position: Int) {
        if (clipboardAdapter.isFiltering) { onClipsChanged(); return }
        clipboardAdapter.notifyItemInserted(position)
        clipboardRecyclerView.smoothScrollToPosition(position)
        updateFilterRow()
    }

    override fun onClipsRemoved(position: Int, count: Int) {
        if (clipboardAdapter.isFiltering) { onClipsChanged(); return }
        clipboardAdapter.notifyItemRangeRemoved(position, count)
        updateFilterRow()
    }

    override fun onClipMoved(oldPosition: Int, newPosition: Int) {
        if (clipboardAdapter.isFiltering) { onClipsChanged(); return }
        clipboardAdapter.notifyItemMoved(oldPosition, newPosition)
        clipboardAdapter.notifyItemChanged(newPosition)
        if (newPosition < oldPosition) clipboardRecyclerView.smoothScrollToPosition(newPosition)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        setToolbarButtonsActivatedStateOnPrefChange(KeyboardSwitcher.getInstance().clipboardStrip!!, key)

        // The setting can only be changed from a settings screen, but adding it to this listener seems necessary: https://github.com/HeliBorg/HeliBoard/pull/1903#issuecomment-3478424606
        if (::clipboardHistoryManager.isInitialized && key == Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST) {
            // Ensure settings are reloaded first
            Settings.getInstance().onSharedPreferenceChanged(prefs, key)
            clipboardHistoryManager.sortHistoryEntries()
            onClipsChanged()
        }
    }

    companion object {
        private const val SEQUENCE_TIMEOUT = 2 * 60 * 1000L
    }
}

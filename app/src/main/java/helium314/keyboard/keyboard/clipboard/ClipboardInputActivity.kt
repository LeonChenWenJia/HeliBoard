// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings

/**
 * Small translucent activity showing a text field above the keyboard. An IME can't host an editable field itself,
 * so (like the emoji search) the clipboard search / rename / edit use a separate activity that is shown on top of the IME.
 * The result is handed back through [pendingQuery] / [pendingPasteId], the clipboard view picks it up when it is shown again.
 */
class ClipboardInputActivity : Activity() {
    private lateinit var mode: String
    private var clipId = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_SEARCH
        clipId = intent.getLongExtra(EXTRA_ID, -1L)
        val dao = ClipboardDao.getInstance(this)
        val entry = dao?.getAll()?.firstOrNull { it.id == clipId }
        // settings are not loaded if the keyboard process was just restarted and this activity was recreated
        val colors = Settings.getValues()?.mColors ?: run { finish(); return }
        val bg = colors.get(ColorType.MAIN_BACKGROUND)
        val fg = colors.get(ColorType.KEY_TEXT)
        val dp = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setBackgroundColor(0x80000000.toInt())
            setOnClickListener { finish() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
            isClickable = true
        }
        root.addView(panel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val field = EditText(this).apply {
            setTextColor(fg)
            setHintTextColor(Color.argb(128, Color.red(fg), Color.green(fg), Color.blue(fg)))
            setSingleLine(mode != MODE_EDIT)
            if (mode == MODE_EDIT) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; maxLines = 6 }
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            hint = getString(if (mode == MODE_SEARCH) R.string.search_field_placeholder else R.string.clipboard_action_rename)
            setText(when (mode) { MODE_RENAME -> entry?.title; MODE_EDIT -> entry?.text; else -> currentQuery })
            setSelection(text.length)
        }

        if (mode == MODE_SEARCH) {
            val results = ListView(this)
            var shown = emptyList<ClipboardHistoryEntry>()
            fun label(e: ClipboardHistoryEntry) = (e.title?.let { "$it – " } ?: "") +
                ((e.text ?: e.ocrText)?.let { ClipboardMenus.toSingleLine(it).take(120) } ?: e.mimeTypes?.firstOrNull() ?: "")
            val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    (super.getView(position, convertView, parent) as TextView).apply { setTextColor(fg); maxLines = 2 }
            }
            results.adapter = adapter
            results.setOnItemClickListener { _, _, i, _ ->
                pendingPasteId = shown[i].id
                finish()
            }
            fun search(q: String) {
                val tokens = q.lowercase().split(' ').filter { it.isNotEmpty() }
                shown = if (tokens.isEmpty()) emptyList() else dao?.getAll()?.filter { it.matches(tokens) }?.take(30) ?: emptyList()
                adapter.clear()
                adapter.addAll(shown.map { label(it) })
            }
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { search(s?.toString() ?: "") }
            })
            search(field.text.toString())
            panel.addView(results, ViewGroup.LayoutParams.MATCH_PARENT, (160 * dp).toInt())
            field.setOnEditorActionListener { _, _, _ ->
                pendingQuery = field.text.toString().trim() // done: keep the query as filter of the clipboard view
                finish()
                true
            }
            panel.addView(field, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            panel.addView(field, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val buttons = LinearLayout(this).apply { gravity = Gravity.END }
            buttons.addView(Button(this).apply { setText(android.R.string.cancel); setOnClickListener { finish() } })
            buttons.addView(Button(this).apply {
                setText(R.string.save)
                setOnClickListener { save(dao, field.text.toString()); finish() }
            })
            panel.addView(buttons)
            if (mode == MODE_RENAME) field.setOnEditorActionListener { _, _, _ -> save(dao, field.text.toString()); finish(); true }
        }
        // edge-to-edge: the window is not resized for the keyboard, so keep the panel above it
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime() or androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, i.top, 0, i.bottom)
            insets
        }
        setContentView(root)
        field.requestFocus()
    }

    private fun save(dao: ClipboardDao?, value: String) {
        if (mode == MODE_RENAME) dao?.rename(clipId, value)
        else dao?.updateText(clipId, value)
    }

    override fun onStop() {
        returned = true
        sendBroadcast(Intent(ACTION_DONE).setPackage(packageName))
        super.onStop()
        if (!isFinishing) finish()
    }

    companion object {
        const val ACTION_DONE = "helium314.keyboard.CLIPBOARD_INPUT_DONE"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_ID = "id"
        const val MODE_SEARCH = "search"
        const val MODE_RENAME = "rename"
        const val MODE_EDIT = "edit"

        /** the filter currently applied in the clipboard view, to prefill the search */
        @JvmStatic var currentQuery: String = ""
        /** set when the activity was closed, so the clipboard view knows it is shown again (and should keep its filter) */
        @JvmStatic var returned = false
        /** search text to apply as filter when the clipboard view is shown again */
        @JvmStatic var pendingQuery: String? = null
        /** entry the user picked in the search results, to be pasted when the clipboard view is shown again */
        @JvmStatic var pendingPasteId: Long? = null

        fun launch(context: Context, mode: String, clipId: Long = -1L) {
            context.startActivity(Intent(context, ClipboardInputActivity::class.java)
                .putExtra(EXTRA_MODE, mode).putExtra(EXTRA_ID, clipId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
        }
    }
}

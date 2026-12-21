// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings

/** Compact voice status and corrections above the keyboard toolbar. */
class VoiceModeView(context: Context, onCancel: () -> Unit, onRetry: () -> Unit, onDone: () -> Unit) : LinearLayout(context) {
    private val colors: Colors = Settings.getValues().mColors
    private val status = TextView(context).apply {
        textSize = 14f
        maxLines = 2
        setPadding(12, 4, 12, 4)
    }
    private val suggestions = LinearLayout(context).apply { orientation = HORIZONTAL }

    init {
        orientation = VERTICAL
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        status.setTextColor(colors.get(ColorType.KEY_TEXT))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(button(R.string.voice_mode_cancel, onCancel))
            addView(button(R.string.voice_mode_retry, onRetry))
            addView(button(R.string.voice_mode_done, onDone))
        })
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(suggestions)
        })
    }

    private fun button(label: Int, action: () -> Unit) = Button(context).apply {
        setText(label)
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        colors.setBackground(this, ColorType.FUNCTIONAL_KEY_BACKGROUND)
        setTextColor(colors.get(ColorType.FUNCTIONAL_KEY_TEXT))
        setOnClickListener { action() }
    }

    fun setStatus(s: CharSequence) { status.text = s }
    fun setListening(listening: Boolean) { isActivated = listening }

    fun setSuggestions(list: List<FuzzyCorrector.Suggestion>, onPick: (FuzzyCorrector.Suggestion) -> Unit) {
        suggestions.removeAllViews()
        list.take(3).forEach { s ->
            suggestions.addView(button(R.string.voice_mode_retry) { onPick(s); suggestions.removeAllViews() }.apply {
                text = "${s.heard} → ${s.candidate}"
            })
        }
    }
}

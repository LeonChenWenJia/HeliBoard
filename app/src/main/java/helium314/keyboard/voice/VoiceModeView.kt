// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R

/** Overlay on top of the keyboard area: status / partial transcript plus cancel and done buttons. */
class VoiceModeView(context: Context, onCancel: () -> Unit, onDone: () -> Unit) : FrameLayout(context) {
    private val text = TextView(context).apply {
        textSize = 18f
        gravity = Gravity.CENTER
        setPadding(32, 16, 32, 16)
    }

    init {
        isClickable = true // swallow touches meant for the keyboard underneath
        val bg = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.colorBackground, bg, true)
        setBackgroundColor(bg.data)
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(Button(context).apply { setText(R.string.voice_mode_cancel); setOnClickListener { onCancel() } })
            addView(Button(context).apply { setText(R.string.voice_mode_done); setOnClickListener { onDone() } })
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(text, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(buttons)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        minimumHeight = (160 * resources.displayMetrics.density).toInt()
    }

    fun setStatus(s: CharSequence) { text.text = s }
}

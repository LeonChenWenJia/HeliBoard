// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.animation.ObjectAnimator
import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings

/**
 * Overlay on top of the keyboard area: pulsing mic, status / live partial transcript, tap-to-fix suggestions,
 * and cancel / retry / done buttons.
 */
class VoiceModeView(context: Context, onCancel: () -> Unit, onRetry: () -> Unit, onDone: () -> Unit) : FrameLayout(context) {
    private val colors: Colors = Settings.getValues().mColors
    private val mic = ImageView(context).apply { setImageResource(R.drawable.ic_voice_new) }
    private val text = TextView(context).apply {
        textSize = 18f
        gravity = Gravity.CENTER
        setPadding(32, 8, 32, 8)
        minLines = 2
    }
    private val suggestions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    private val pulse = ObjectAnimator.ofFloat(mic, ALPHA, 1f, 0.3f).apply {
        duration = 700; repeatCount = ObjectAnimator.INFINITE; repeatMode = ObjectAnimator.REVERSE
    }

    init {
        isClickable = true // swallow touches meant for the keyboard underneath
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        colors.setColor(mic, ColorType.ACTION_KEY_BACKGROUND)
        text.setTextColor(colors.get(ColorType.KEY_TEXT))
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(themedButton().apply { setText(R.string.voice_mode_cancel); setOnClickListener { onCancel() } })
            addView(themedButton().apply { setText(R.string.voice_mode_retry); setOnClickListener { onRetry() } })
            addView(themedButton().apply { setText(R.string.voice_mode_done); setOnClickListener { onDone() } })
        }
        val dp = resources.displayMetrics.density
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(mic, LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt()))
            addView(text, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(suggestions)
            addView(buttons)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        minimumHeight = (200 * dp).toInt()
        pulse.start()
    }

    private fun themedButton() = Button(context).apply {
        colors.setBackground(this, ColorType.FUNCTIONAL_KEY_BACKGROUND)
        setTextColor(colors.get(ColorType.FUNCTIONAL_KEY_TEXT))
    }

    fun setStatus(s: CharSequence) { text.text = s }

    fun setListening(listening: Boolean) {
        if (listening) pulse.start() else { pulse.cancel(); mic.alpha = 0.3f }
    }

    fun setSuggestions(list: List<FuzzyCorrector.Suggestion>, onPick: (FuzzyCorrector.Suggestion) -> Unit) {
        suggestions.removeAllViews()
        list.take(3).forEach { s ->
            suggestions.addView(themedButton().apply {
                text = "${s.heard} → ${s.candidate}"
                isAllCaps = false
                setOnClickListener { onPick(s); suggestions.removeView(this) }
            })
        }
    }

    override fun onDetachedFromWindow() { pulse.cancel(); super.onDetachedFromWindow() }
}

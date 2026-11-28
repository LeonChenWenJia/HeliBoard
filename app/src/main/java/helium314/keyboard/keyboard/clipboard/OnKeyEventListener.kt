// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

interface OnKeyEventListener {

    fun onKeyDown(clipId: Long)

    fun onKeyUp(clipId: Long)

    /** returns true if handled */
    fun onKeyLongPress(clipId: Long, view: android.view.View): Boolean = false

}
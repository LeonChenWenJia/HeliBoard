// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceEditingTest {
    private val actions = listOf(
        VoiceAction.Text("hello"), VoiceAction.DeleteLastWord,
        VoiceAction.Literal("."), VoiceAction.GoToStart, VoiceAction.Undo,
        VoiceAction.MakeList(false),
    )

    @Test fun `unchanged editor keeps speech and commands in order`() {
        assertEquals(actions, safeVoiceActions(actions, true))
    }

    @Test fun `changed editor keeps dictated text but drops delayed commands`() {
        assertEquals(listOf(VoiceAction.Text("hello"), VoiceAction.Literal(".")), safeVoiceActions(actions, false))
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.voice.VoiceClearMode
import helium314.keyboard.latin.voice.VoiceClearMode.*
import helium314.keyboard.latin.voice.VoiceCommand
import helium314.keyboard.latin.voice.VoiceCommandMatcher
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceCommandMatcherTest {
    private fun m(s: String, c: VoiceClearMode = TRAILING, send: Boolean = false) = VoiceCommandMatcher.match(s, c, send)

    @Test fun bareClear() {
        assertEquals(VoiceCommand.Clear, m("clear"))
        assertEquals(VoiceCommand.Clear, m("Clear."))
        assertEquals(VoiceCommand.Clear, m("clear", STRICT))
    }

    @Test fun trailingClear() {
        assertEquals(VoiceCommand.Clear, m("hello there clear"))
        assertEquals(VoiceCommand.Clear, m("hello there, Clear!"))
        assertEquals(VoiceCommand.Text("hello there clear", ), m("hello there clear", STRICT))
        assertEquals(VoiceCommand.Text("hello there clear"), m("hello there clear", OFF))
        assertEquals(VoiceCommand.Text("clear skies ahead"), m("clear skies ahead"))
    }

    @Test fun clearAll() {
        assertEquals(VoiceCommand.ClearAll, m("clear all"))
        assertEquals(VoiceCommand.ClearAll, m("Clear everything"))
        assertEquals(VoiceCommand.ClearAll, m("clear all", STRICT))
        assertEquals(VoiceCommand.Text("clear all"), m("clear all", OFF))
        assertEquals(VoiceCommand.Clear, m("please clear all clear"))
    }

    @Test fun strictSend() {
        assertEquals(VoiceCommand.Send, m("send"))
        assertEquals(VoiceCommand.Send, m("Send."))
        assertEquals(VoiceCommand.Text("please send"), m("please send"))
        assertEquals(VoiceCommand.Send, m("send", OFF))
    }

    @Test fun sendVariants() {
        for (t in listOf("SEND", "Send!", "  send  ", "send\n", "\"send\"")) assertEquals(VoiceCommand.Send, m(t), t)
        assertEquals(VoiceCommand.Send, m("send", send = true))
        assertEquals(VoiceCommand.Text("send it"), m("send it"))
        assertEquals(VoiceCommand.Text("send send"), m("send send"))
        assertEquals(VoiceCommand.Send, m("send", STRICT))
    }

    @Test fun aggressiveSend() {
        assertEquals(VoiceCommand.Send, m("see you soon send", send = true))
        assertEquals(VoiceCommand.Text("send me the file"), m("send me the file", send = true))
    }

    @Test fun plainText() {
        assertEquals(VoiceCommand.Text("hello world"), m("hello world"))
        assertEquals(VoiceCommand.Text(""), m(""))
        assertEquals(VoiceCommand.Text("sender"), m("sender", send = true))
    }

    @Test fun textBeforeLastWord() {
        assertEquals("see you soon", VoiceCommandMatcher.textBeforeLastWord("see you soon send"))
        assertEquals("", VoiceCommandMatcher.textBeforeLastWord("send"))
    }
}

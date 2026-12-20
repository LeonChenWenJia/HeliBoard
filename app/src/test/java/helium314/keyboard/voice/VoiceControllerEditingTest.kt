// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.os.Looper
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import helium314.keyboard.latin.LatinIME
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class VoiceControllerEditingTest {
    @Test fun `manual edit while processing preserves dictation and drops commands`() = checkPendingEdit(true)
    @Test fun `cursor move while processing preserves dictation and drops commands`() = checkPendingEdit(false)

    private fun checkPendingEdit(manualEdit: Boolean) {
        val ime = Mockito.mock(LatinIME::class.java)
        val connection = Mockito.mock(InputConnection::class.java)
        Mockito.`when`(ime.currentInputConnection).thenReturn(connection)
        Mockito.`when`(connection.getTextBeforeCursor(anyInt(), anyInt())).thenReturn("")
        var selection = 0
        Mockito.`when`(connection.getExtractedText(any(ExtractedTextRequest::class.java), anyInt())).thenAnswer {
            ExtractedText().apply { text = "example"; selectionStart = selection; selectionEnd = selection }
        }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pipeline = VoicePipeline(null, CommandGrammar { listOf(VoiceAction.Text("hello"), VoiceAction.DeleteLastWord) },
            TranscriptPostProcessor { text, _ -> entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); text })
        val controller = VoiceModeController(ime)
        setField(controller, "state", VoiceModeController.State.LISTENING)
        setField(controller, "pipeline", pipeline)
        controller.onFinal("hello")
        check(entered.await(5, TimeUnit.SECONDS))
        if (manualEdit) controller.editorChanged() else selection = 3
        release.countDown()
        val worker = field(controller, "worker") as ExecutorService
        worker.submit {}.get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        Mockito.verify(ime).onTextInput("hello")
        Mockito.verify(ime, Mockito.never()).onCodeInput(anyInt(), anyInt(), anyInt(), Mockito.anyBoolean())
        worker.shutdownNow()
    }

    private fun field(target: Any, name: String): Any? = target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)
    private fun setField(target: Any, name: String, value: Any) {
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }
}

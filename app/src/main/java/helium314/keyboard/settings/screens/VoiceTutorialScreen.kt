// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import helium314.keyboard.settings.SearchSettingsScreen

private class TutorialStep(val section: String, val say: String, val expected: String)

private val STEPS = listOf(
    TutorialStep("Numbered list / bullet list", "one is test. two is test two. three is test three", "1. Test\n2. Test 2\n3. Test 3"),
    TutorialStep("Numbered list / bullet list", "start numbered list test next number test two next number test three", "1. Test\n2. Test 2\n3. Test 3"),
    TutorialStep("Numbered list / bullet list", "bullet apple bullet pear", "- Apple\n- Pear"),
    TutorialStep("Numbered list / bullet list", "indent (cursor at the start of a line)", "\t"),
    TutorialStep("Numbered list / bullet list", "unindent (type a tab first, then say it)", ""),
    TutorialStep("Punctuation and formatting", "hello period", "Hello."),
    TutorialStep("Punctuation and formatting", "done full stop", "Done."),
    TutorialStep("Punctuation and formatting", "hello comma world", "Hello, world"),
    TutorialStep("Punctuation and formatting", "really question mark", "Really?"),
    TutorialStep("Punctuation and formatting", "wow exclamation mark", "Wow!"),
    TutorialStep("Punctuation and formatting", "stop exclamation point", "Stop!"),
    TutorialStep("Punctuation and formatting", "note colon buy milk", "Note: buy milk"),
    TutorialStep("Punctuation and formatting", "one semicolon two", "One; two"),
    TutorialStep("Punctuation and formatting", "well hyphen known", "Well-known"),
    TutorialStep("Punctuation and formatting", "wait dash what", "Wait - what"),
    TutorialStep("Punctuation and formatting", "wait ellipsis", "Wait..."),
    TutorialStep("Punctuation and formatting", "he said open quote hi close quote", "He said \"hi\""),
    TutorialStep("Punctuation and formatting", "see open bracket note close bracket", "See [note]"),
    TutorialStep("Punctuation and formatting", "tom ampersand jerry", "Tom & Jerry"),
    TutorialStep("Punctuation and formatting", "mail at sign home", "Mail @home"),
    TutorialStep("Punctuation and formatting", "hashtag fun", "#fun"),
    TutorialStep("Punctuation and formatting", "ten percent sign", "10%"),
    TutorialStep("Punctuation and formatting", "note asterisk", "Note*"),
    TutorialStep("Punctuation and formatting", "and slash or", "And/or"),
    TutorialStep("Punctuation and formatting", "line one new line line two", "Line one\nLine two"),
    TutorialStep("Punctuation and formatting", "capitalize hello", "Hello"),
    TutorialStep("Punctuation and formatting", "all caps hello", "HELLO"),
    TutorialStep("Currencies", "twenty ringgit", "RM20"),
    TutorialStep("Currencies", "twenty dollars", "$20"),
)

private fun visible(s: String) = s.replace("\t", "⇥").replace("\n", "↵")

@Composable
fun VoiceTutorialScreen(onClickBack: () -> Unit) {
    SearchSettingsScreen(onClickBack = onClickBack, title = "Voice typing tutorial", settings = emptyList()) {
        var index by remember { mutableStateOf(0) }
        val texts = remember { mutableStateOf(List(STEPS.size) { "" }) }
        val step = STEPS[index]
        val actual = texts.value[index]
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${step.section} · step ${index + 1} of ${STEPS.size}", style = MaterialTheme.typography.titleMedium)
            Text("Tap the field, switch to HeliBoard, start voice typing and say:")
            Text("“${step.say}”", style = MaterialTheme.typography.titleLarge)
            Text("Expected: ${visible(step.expected)}", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(actual, { v -> texts.value = texts.value.toMutableList().also { it[index] = v } },
                Modifier.fillMaxWidth(), minLines = 3)
            if (actual.isNotEmpty()) {
                if (actual.trim() == step.expected.trim()) Text("✓ Matches", color = Color(0xFF2E7D32))
                else Text("✗ Expected: ${visible(step.expected)}\nActual: ${visible(actual)}", color = Color(0xFFC62828))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { index-- }, enabled = index > 0) { Text("Back") }
                Button(onClick = { index++ }, enabled = index < STEPS.size - 1) { Text("Next") }
            }
        }
    }
}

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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import helium314.keyboard.settings.SearchSettingsScreen

private class TutorialStep(val section: String, val say: String, val expected: String, val initial: String = "")

private val STEPS = listOf(
    TutorialStep("Lists|Numbered list", "one is test. two is test two. three is test three", "1. Test\n2. Test 2\n3. Test 3"),
    TutorialStep("Lists|Numbered list", "start numbered list test next number test two next number test three", "1. Test\n2. Test 2\n3. Test 3"),
    TutorialStep("Lists|Bullet list", "bullet apple bullet pear", "- Apple\n- Pear"),
    TutorialStep("Lists|Indent", "indent", "\tline", "line"),
    TutorialStep("Lists|Indent", "unindent", "line", "\tline"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "hello period", "Hello."),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "done full stop", "Done."),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "hello comma world", "Hello, world"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "really question mark", "Really?"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "wow exclamation mark", "Wow!"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "stop exclamation point", "Stop!"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "note colon buy milk", "Note: buy milk"),
    TutorialStep("Punctuation and formatting|Sentence punctuation", "one semicolon two", "One; two"),
    TutorialStep("Punctuation and formatting|Dashes, quotes and brackets", "well hyphen known", "Well-known"),
    TutorialStep("Punctuation and formatting|Dashes, quotes and brackets", "wait dash what", "Wait \u2014 what"),
    TutorialStep("Punctuation and formatting|Dashes, quotes and brackets", "wait ellipsis", "Wait..."),
    TutorialStep("Punctuation and formatting|Dashes, quotes and brackets", "he said open quote hi close quote", "He said \"hi\""),
    TutorialStep("Punctuation and formatting|Dashes, quotes and brackets", "see open bracket note close bracket", "See [note]"),
    TutorialStep("Punctuation and formatting|Symbols", "rock ampersand roll", "Rock & roll"),
    TutorialStep("Punctuation and formatting|Symbols", "user at sign example", "User@example"),
    TutorialStep("Punctuation and formatting|Symbols", "hashtag fun", "#fun"),
    TutorialStep("Punctuation and formatting|Symbols", "ten percent sign", "Ten%"),
    TutorialStep("Punctuation and formatting|Symbols", "note asterisk", "Note*"),
    TutorialStep("Punctuation and formatting|Symbols", "and slash or", "And/or"),
    TutorialStep("Punctuation and formatting|New line and capitalization", "line one new line line two", "Line one\nLine two"),
    TutorialStep("Punctuation and formatting|New line and capitalization", "capitalize hello", "Hello"),
    TutorialStep("Punctuation and formatting|New line and capitalization", "all caps hello", "HELLO"),
    TutorialStep("Currencies|Currencies", "twenty ringgit", "RM20"),
    TutorialStep("Currencies|Currencies", "twenty dollars", "$20"),
)

private fun visible(s: String) = s.replace("\t", "⇥").replace("\n", "↵")

@Composable
fun VoiceTutorialScreen(onClickBack: () -> Unit) {
    SearchSettingsScreen(onClickBack = onClickBack, title = "Voice typing tutorial", settings = emptyList()) {
        var index by remember { mutableStateOf(0) }
        val texts = remember { mutableStateOf(STEPS.map { it.initial }) }
        val step = STEPS[index]
        val actual = texts.value[index]
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var showToc by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { showToc = !showToc }) { Text(if (showToc) "Hide contents" else "Contents") }
            if (showToc) {
                var group = ""
                STEPS.indices.distinctBy { STEPS[it].section }.forEach { i ->
                    val (g, sub) = STEPS[i].section.split("|")
                    if (g != group) { group = g; Text(g, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                    TextButton(onClick = { index = i; showToc = false }) { Text(sub) }
                }
            }
            Text("${step.section.replace("|", " › ")} · step ${index + 1} of ${STEPS.size}", style = MaterialTheme.typography.titleMedium)
            Text("Tap the field, switch to HeliBoard, start voice typing and say:")
            Text("“${step.say}”", style = MaterialTheme.typography.titleLarge)
            Text("Expected: ${visible(step.expected)}", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(actual, { v -> texts.value = texts.value.toMutableList().also { it[index] = v } },
                Modifier.fillMaxWidth(), minLines = 3)
            if (actual != step.initial) {
                if (actual.trimEnd() == step.expected.trimEnd()) Text("✓ Matches", color = Color(0xFF2E7D32))
                else Text("✗ Expected: ${visible(step.expected)}\nActual: ${visible(actual)}", color = Color(0xFFC62828))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { index-- }, enabled = index > 0) { Text("Back") }
                Button(onClick = { index++ }, enabled = index < STEPS.size - 1) { Text("Next") }
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

/**
 * Final transcript -> editor actions: fuzzy correction, command grammar, then post-processing of the dictated text only.
 * May block (cloud post-processing), run it off the main thread.
 */
class VoicePipeline(
    private val corrector: FuzzyCorrector?,
    private val grammar: CommandGrammar,
    private val postProcessor: TranscriptPostProcessor,
) {
    class Output(val actions: List<VoiceAction>, val suggestions: List<FuzzyCorrector.Suggestion>)

    fun run(raw: String, textBeforeCursor: CharSequence): Output {
        val corrected = corrector?.correct(raw)
        val actions = grammar.parse(corrected?.text ?: raw)
        var context = StringBuilder(textBeforeCursor)
        val out = ArrayList<VoiceAction>()
        for (a in actions) {
            when (a) {
                is VoiceAction.Text -> {
                    val processed = postProcessor.process(a.text, context)
                    if (processed.isNotBlank()) {
                        out.add(VoiceAction.Text(processed))
                        context.append(' ').append(processed)
                    }
                }
                is VoiceAction.Literal -> { out.add(a); context.append(a.text) }
                is VoiceAction.ListItem -> { out.add(a); context.append('\n').append(a.marker) }
                else -> out.add(a)
            }
        }
        return Output(out, corrected?.suggestions ?: emptyList())
    }
}

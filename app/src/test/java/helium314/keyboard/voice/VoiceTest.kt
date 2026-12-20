// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RulesPostProcessorTest {
    private val rules = RulesPostProcessor()

    @Test fun `all caps asr output is lowercased and sentence start capitalized`() =
        assertEquals("Hello world", rules.process("HELLO WORLD", ""))

    @Test fun `no capitalization in the middle of a sentence`() =
        assertEquals("world", rules.process("world", "hello "))

    @Test fun `capitalizes after sentence end in editor`() =
        assertEquals("Next one", rules.process("next one", "Done. "))

    @Test fun `capitalizes after newline`() =
        assertEquals("Next", rules.process("next", "line\n"))

    @Test fun `fixes lone i and contractions`() {
        assertEquals("Yes I think I'm right", rules.process("yes i think i'm right", ""))
    }

    @Test fun `removes filler words`() =
        assertEquals("So I went home", rules.process("so um i went uh home", ""))

    @Test fun `capitalizes inside text after a period`() =
        assertEquals("One. Two", rules.process("one. two", ""))

    @Test fun `optional final period`() {
        assertEquals("Hi there.", RulesPostProcessor(true).process("hi there", ""))
        assertEquals("Really?", RulesPostProcessor(true).process("really?", ""))
    }

    @Test fun `blank stays blank`() = assertEquals("", rules.process("  ", ""))
}

class CurrencyRulesTest {
    private val rules = RulesPostProcessor()
    private fun c(s: String) = rules.process(s, "x ")

    @Test fun `ringgit words and digits`() {
        assertEquals("pay RM20 now", c("pay twenty ringgit now"))
        assertEquals("pay RM20 now", c("pay 20 ringgit now"))
        assertEquals("RM1", c("one ringgit"))
    }
    @Test fun `dollars`() = assertEquals("it costs $20", c("it costs twenty dollars"))
    @Test fun `long spoken numbers`() {
        assertEquals("RM1,250", c("one thousand two hundred and fifty ringgit"))
        assertEquals("$100", c("a hundred dollars"))
        assertEquals("RM25", c("twenty-five ringgit"))
        assertEquals("RM2,500,000", c("two point five million ringgit"))
        assertEquals("RM1,250", c("1,250 ringgit"))
        assertEquals("RM3,000", c("3 thousand ringgit"))
    }
    @Test fun `decimals and cents`() {
        assertEquals("$5.50", c("five dollars and fifty cents"))
        assertEquals("RM12.05", c("twelve ringgit five sen"))
        assertEquals("RM12.50", c("twelve point five ringgit"))
        assertEquals("RM12.50", c("12.5 ringgit"))
        assertEquals("RM0.50", c("fifty sen"))
        assertEquals("$0.75", c("seventy five cents"))
    }
    @Test fun `RM and MYR`() {
        assertEquals("RM20", c("rm twenty"))
        assertEquals("RM20", c("RM 20"))
        assertEquals("MYR 20", c("20 myr"))
    }
    @Test fun `punctuation is kept`() = assertEquals("send RM20.", c("send twenty ringgit."))
    @Test fun `non currency text is untouched`() {
        assertEquals("I have twenty apples", c("I have twenty apples"))
        assertEquals("twenty five people came", c("twenty five people came"))
        assertEquals("a hundred times", c("a hundred times"))
    }
    @Test fun `two amounts`() = assertEquals("RM5 or $6", c("five ringgit or six dollars"))
}

class FuzzyCorrectorTest {
    private val corrector = FuzzyCorrector(listOf("Leon", "Chenwenjia", "HeliBoard", "Zhang"))

    @Test fun `exact match restores casing`() =
        assertEquals("hi Leon", corrector.correct("hi leon").text)

    @Test fun `one edit replacement`() {
        assertEquals("open HeliBoard", corrector.correct("open heliboad").text)
    }

    @Test fun `two edits give a suggestion and keep the text`() {
        val r = corrector.correct("see heliboxrt")
        assertEquals("see heliboxrt", r.text)
        assertEquals(listOf(FuzzyCorrector.Suggestion("heliboxrt", "HeliBoard")), r.suggestions)
    }

    @Test fun `short and unrelated words are untouched`() =
        assertEquals("the cat sat", corrector.correct("the cat sat").text)

    @Test fun `multi word hotwords`() {
        val c = FuzzyCorrector(listOf("Petaling Jaya", "Nasi Lemak", "Touch 'n Go"))
        assertEquals("go to Petaling Jaya now", c.correct("go to petaling jaya now").text)
        assertEquals("Nasi Lemak!", c.correct("nasi lemack!").text)
        assertEquals("a Touch 'n Go card", c.correct("a touch n go card").text)
        assertEquals("nasi goreng", c.correct("nasi goreng").text)
    }

    @Test fun `empty hotwords do nothing`() = assertEquals("abc", FuzzyCorrector(emptyList()).correct("abc").text)

    @Test fun `edit distance`() {
        assertEquals(0, FuzzyCorrector.editDistance("abc", "abc"))
        assertEquals(1, FuzzyCorrector.editDistance("abc", "abd"))
        assertEquals(3, FuzzyCorrector.editDistance("kitten", "sitting"))
        assertTrue(FuzzyCorrector.editDistance("abcdef", "uvwxyz", 2) > 2)
    }
}

class TalonGrammarTest {
    private val g = TalonGrammar()
    private fun text(s: String) = VoiceAction.Text(s)

    @Test fun `plain text passes through`() = assertEquals(listOf(text("hello there")), g.parse("hello there"))

    @Test fun `spoken punctuation`() = assertEquals(
        listOf(text("hello"), VoiceAction.Literal(","), text("how are you"), VoiceAction.Literal("?")),
        g.parse("hello comma how are you question mark"))

    @Test fun `multi word phrases win over single words`() =
        assertEquals(listOf(text("a"), VoiceAction.Literal("\n\n"), text("b")), g.parse("a new paragraph b"))

    @Test fun `undo and delete`() =
        assertEquals(listOf(VoiceAction.Undo, VoiceAction.DeleteLastWord), g.parse("scratch that delete last word"))

    @Test fun `navigation`() =
        assertEquals(listOf(VoiceAction.GoToStart, VoiceAction.GoToEnd), g.parse("go to start go to the end"))

    @Test fun `numbered list counter`() = assertEquals(
        listOf(VoiceAction.Literal("\n1. "), text("eggs"), VoiceAction.Literal("\n2. "), text("milk")),
        g.parse("start numbered list eggs next number milk"))

    @Test fun `bullets`() =
        assertEquals(listOf(VoiceAction.Literal("\n- "), text("one")), g.parse("bullet one"))

    @Test fun `make list`() =
        assertEquals(listOf(VoiceAction.MakeList(true), VoiceAction.MakeList(false)), g.parse("make that a numbered list make that a bullet list"))

    @Test fun `asr trailing punctuation on command words is ignored`() =
        assertEquals(listOf(text("hi"), VoiceAction.Literal(".")), g.parse("hi period."))

    @Test fun `blank gives nothing`() = assertEquals(emptyList(), g.parse("   "))
}

class VoicePipelineTest {
    @Test fun `corrects, parses commands and post-processes only dictated text`() {
        val p = VoicePipeline(FuzzyCorrector(listOf("Leon")), TalonGrammar(), RulesPostProcessor())
        val out = p.run("hello leon comma how are you question mark", "")
        assertEquals(
            listOf(VoiceAction.Text("Hello Leon"), VoiceAction.Literal(","), VoiceAction.Text("how are you"), VoiceAction.Literal("?")),
            out.actions)
    }

    @Test fun `text after a sentence end literal is capitalized`() {
        val p = VoicePipeline(null, TalonGrammar(), RulesPostProcessor())
        assertEquals(
            listOf(VoiceAction.Text("One"), VoiceAction.Literal("."), VoiceAction.Text("Two")),
            p.run("one period two", "").actions)
    }
}

class SentencePieceTest {
    @Test fun `vocab is read from a model proto`() {
        // ModelProto { pieces { piece: "ab" score: 1.0 } pieces { piece: "c" score: -2.0 } }
        fun piece(s: String, scoreBits: Int): ByteArray {
            val inner = byteArrayOf(0x0a, s.length.toByte()) + s.toByteArray() +
                byteArrayOf(0x15, scoreBits.toByte(), (scoreBits shr 8).toByte(), (scoreBits shr 16).toByte(), (scoreBits shr 24).toByte())
            return byteArrayOf(0x0a, inner.size.toByte()) + inner
        }
        val bytes = piece("ab", java.lang.Float.floatToIntBits(1.0f)) + piece("c", java.lang.Float.floatToIntBits(-2.0f))
        assertEquals("ab\t1.0\nc\t-2.0\n", SentencePiece.vocabFromModel(bytes))
    }

    @Test fun `skips length delimited fields after the pieces`() {
        fun piece(p: String, score: Int): ByteArray {
            val body = byteArrayOf(0x0a, p.length.toByte()) + p.toByteArray() +
                byteArrayOf(0x15, score.toByte(), (score shr 8).toByte(), (score shr 16).toByte(), (score shr 24).toByte())
            return byteArrayOf(0x0a, body.size.toByte()) + body
        }
        val trainerSpec = byteArrayOf(0x12, 3, 1, 2, 3) // field 2, length delimited, as in a real bpe.model
        val bytes = piece("ab", java.lang.Float.floatToIntBits(1.0f)) + trainerSpec + byteArrayOf(0x1a, 1, 9)
        assertEquals("ab\t1.0\n", SentencePiece.vocabFromModel(bytes))
    }
}

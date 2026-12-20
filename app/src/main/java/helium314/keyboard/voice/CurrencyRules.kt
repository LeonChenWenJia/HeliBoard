// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Deterministic spoken-currency formatting: "twenty ringgit" / "20 ringgit" -> RM20, "one thousand two hundred and fifty
 * dollars" -> $1,250, "five dollars and fifty cents" -> $5.50, "fifty sen" -> RM0.50, "rm twenty" -> RM20.
 * Ringgit/RM -> "RM", dollars -> "$", MYR/USD codes stay as codes ("MYR 20").
 */
object CurrencyRules {
    private class Cur(val symbol: String, val minor: String, val space: Boolean = false)
    private val RM = Cur("RM", "sen")
    private val USD = Cur("$", "cents")
    private val CURRENCIES = mapOf(
        "ringgit" to RM, "ringgits" to RM, "rm" to RM,
        "dollar" to USD, "dollars" to USD,
        "myr" to Cur("MYR", "sen", true), "usd" to Cur("USD", "cents", true),
    )
    private val MINOR = mapOf("sen" to RM, "cent" to USD, "cents" to USD)
    private val UNITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { it.value to it.index }
    private val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety").withIndex().associate { it.value to (it.index + 2) * 10 }
    private val SCALES = mapOf("thousand" to 1_000L, "million" to 1_000_000L, "billion" to 1_000_000_000L)
    private val DIGITS = Regex("^(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?$")
    private val HYPHEN = Regex("\\b(${TENS.keys.joinToString("|")})-(one|two|three|four|five|six|seven|eight|nine)\\b", RegexOption.IGNORE_CASE)

    private class Tok(val core: String, val trail: String) {
        val lower = core.lowercase()
    }
    private class Parsed(val value: BigDecimal, val next: Int)

    fun format(text: String): String {
        val toks = HYPHEN.replace(text) { "${it.groupValues[1]} ${it.groupValues[2]}" }.split(' ').filter { it.isNotEmpty() }.map {
            val core = it.trimEnd('.', ',', '!', '?', ';', ':')
            Tok(core, it.substring(core.length))
        }
        val out = ArrayList<String>()
        var i = 0
        while (i < toks.size) {
            val m = matchAt(toks, i)
            if (m == null) { out.add(toks[i].core + toks[i].trail); i++ } else { out.add(m.first); i = m.second }
        }
        return out.joinToString(" ")
    }

    /** Returns the replacement text and the index of the next unconsumed token. */
    private fun matchAt(t: List<Tok>, i: Int): Pair<String, Int>? {
        // prefix form: "rm twenty", "myr 20"
        val pre = CURRENCIES[t[i].lower]
        if (pre != null && t[i].trail.isEmpty() && t[i].lower in setOf("rm", "myr", "usd")) {
            val p = parseNumber(t, i + 1) ?: return null
            val last = p.next - 1
            return render(pre, p.value) + t[last].trail to p.next
        }
        val whole = parseNumber(t, i) ?: return null
        val ci = whole.next
        if (ci >= t.size) return null
        val cur = CURRENCIES[t[ci].lower]
        if (cur != null && t[ci - 1].trail.isEmpty()) {
            var value = whole.value
            var next = ci + 1
            val trail = t[ci].trail
            // "and fifty cents" / "fifty sen" right after the major amount
            if (trail.isEmpty() && next < t.size) {
                var k = next
                if (t[k].lower == "and" && t[k].trail.isEmpty()) k++
                val minor = if (k < t.size) parseNumber(t, k) else null
                if (minor != null && minor.next < t.size && minor.value.scale() <= 0 && minor.value < BigDecimal(100) &&
                    t[minor.next].lower in listOf(cur.minor, "cent") && t[minor.next - 1].trail.isEmpty()) {
                    value += minor.value.divide(BigDecimal(100))
                    next = minor.next + 1
                    return render(cur, value) + t[next - 1].trail to next
                }
            }
            return render(cur, value) + trail to next
        }
        // standalone "fifty cents" / "fifty sen"
        val minorCur = MINOR[t[ci].lower]
        if (minorCur != null && t[ci - 1].trail.isEmpty() && whole.value.scale() <= 0 && whole.value < BigDecimal(100))
            return render(minorCur, whole.value.divide(BigDecimal(100))) + t[ci].trail to ci + 1
        return null
    }

    private fun render(cur: Cur, v: BigDecimal): String {
        val scaled = if (v.stripTrailingZeros().scale() > 0) v.setScale(2, RoundingMode.HALF_UP) else v.setScale(0, RoundingMode.HALF_UP)
        val str = scaled.toPlainString()
        val intPart = str.substringBefore('.').reversed().chunked(3).joinToString(",").reversed()
        val frac = if ('.' in str) "." + str.substringAfter('.') else ""
        return cur.symbol + (if (cur.space) " " else "") + intPart + frac
    }

    /** Parses a number made of digits or spoken words starting at [start]; null if there is none. */
    private fun parseNumber(t: List<Tok>, start: Int): Parsed? {
        var i = start
        if (i >= t.size) return null
        val first = t[i]
        if (DIGITS.matches(first.core)) {
            var v = BigDecimal(first.core.replace(",", ""))
            i++
            if (first.trail.isEmpty() && i < t.size) {
                val s = scaleOf(t[i])
                if (s != null) { v = v.multiply(s); i++ }
            }
            return Parsed(v, i)
        }
        var total = BigDecimal.ZERO
        var cur = 0L
        var any = false
        var last = 0 // 0 none, 1 unit 1-9, 2 tens, 3 teens/ten, 4 hundred
        loop@ while (i < t.size) {
            val w = t[i].lower
            val u = UNITS[w]
            val ty = TENS[w]
            when {
                u != null && u in 1..9 && last != 1 && last != 3 -> { cur += u; last = 1 }
                u != null && u >= 10 && (last == 0 || last == 4) -> { cur += u; last = 3 }
                ty != null && (last == 0 || last == 4) -> { cur += ty; last = 2 }
                u == 0 && !any && cur == 0L && last == 0 -> { any = true; last = 3 }
                w == "a" && !any && cur == 0L && i + 1 < t.size && (t[i + 1].lower == "hundred" || t[i + 1].lower in SCALES) -> { cur = 1; last = 1; any = true; i++; continue@loop }
                w == "hundred" && last != 4 -> { cur = (if (cur == 0L) 1 else cur) * 100; last = 4 }
                w in SCALES && (any || cur > 0L) && t[i - 1].lower != w -> {
                    total += BigDecimal(if (cur == 0L) 1 else cur).multiply(BigDecimal(SCALES.getValue(w))); cur = 0; last = 0
                }
                w == "and" && any && i + 1 < t.size && (UNITS.containsKey(t[i + 1].lower) || TENS.containsKey(t[i + 1].lower)) &&
                    (last == 0 || last == 4) && (total.signum() > 0 || cur >= 100) && t[i].trail.isEmpty() && t[i - 1].trail.isEmpty() -> { i++; continue@loop }
                w == "point" && any && t[i - 1].trail.isEmpty() -> {
                    // spoken decimals: "twelve point five" (digit by digit); optional scale word after it
                    var j = i + 1
                    val digits = StringBuilder()
                    while (j < t.size && UNITS[t[j].lower]?.let { it in 0..9 } == true) { digits.append(UNITS.getValue(t[j].lower)); j++ }
                    if (digits.isEmpty()) break@loop
                    var v = (total + BigDecimal(cur)).add(BigDecimal("0.$digits"))
                    if (t[j - 1].trail.isEmpty() && j < t.size) scaleOf(t[j])?.let { v = v.multiply(it); j++ }
                    return Parsed(v, j)
                }
                else -> break@loop
            }
            any = true
            i++
            if (t[i - 1].trail.isNotEmpty()) break
        }
        if (!any) return null
        return Parsed(total + BigDecimal(cur), i)
    }

    private fun scaleOf(t: Tok): BigDecimal? =
        if (t.lower == "hundred") BigDecimal(100) else SCALES[t.lower]?.let { BigDecimal(it) }
}

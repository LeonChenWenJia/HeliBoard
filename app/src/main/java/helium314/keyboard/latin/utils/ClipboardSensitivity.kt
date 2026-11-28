// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

/** Heuristics for clipboard content that looks like a secret (JWT, private key, credit card number). */
object ClipboardSensitivity {
    private val JWT = Regex("^eyJ[A-Za-z0-9_-]{5,}\\.eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*$")
    private val PEM = Regex("-----BEGIN [A-Z ]*(PRIVATE KEY|PGP PRIVATE KEY BLOCK)-----")
    private val CARD = Regex("^(?:\\d[ -]?){13,19}$")

    fun looksSensitive(text: String): Boolean {
        val t = text.trim()
        if (t.length > 20_000) return false
        return JWT.matches(t) || PEM.containsMatchIn(t) || (CARD.matches(t) && luhn(t))
    }

    private fun luhn(s: String): Boolean {
        val digits = s.filter { it.isDigit() }.map { it - '0' }
        if (digits.size !in 13..19) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, d ->
            sum += if (i % 2 == 1) (d * 2).let { if (it > 9) it - 9 else it } else d
        }
        return sum % 10 == 0
    }
}

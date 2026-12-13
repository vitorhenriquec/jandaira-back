package jandaira.accounts.domain

import jandaira.accounts.domain.ViolationCode.MISSING_DIGIT
import jandaira.accounts.domain.ViolationCode.MISSING_LOWERCASE
import jandaira.accounts.domain.ViolationCode.MISSING_SYMBOL
import jandaira.accounts.domain.ViolationCode.MISSING_UPPERCASE
import jandaira.accounts.domain.ViolationCode.REPEATED_CHARACTER
import jandaira.accounts.domain.ViolationCode.REQUIRED
import jandaira.accounts.domain.ViolationCode.TOO_SHORT
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** Os mesmos exemplos testam a regra no site, em `tests/unit/passwordRule.test.ts` de jandaira-web. */
class PasswordTest {
    private val refused = mapOf(
        "" to listOf(REQUIRED),
        "Bola#73" to listOf(TOO_SHORT),
        "bola#73fim" to listOf(MISSING_UPPERCASE),
        "BOLA#73FIM" to listOf(MISSING_LOWERCASE),
        "Bola#sedfi" to listOf(MISSING_DIGIT),
        "Bolas73fim" to listOf(MISSING_SYMBOL),
        "Bolas 73fi" to listOf(MISSING_SYMBOL),
        "Bolas 73fi" to listOf(MISSING_SYMBOL),
        // U+FEFF é um espaço invisível: não pode valer como sinal.
        "Bolas\uFEFF73fi" to listOf(MISSING_SYMBOL),
        "Bolaé73fim" to listOf(MISSING_SYMBOL),
        "bolas73fim" to listOf(MISSING_UPPERCASE, MISSING_SYMBOL),
        "Bola#77fim" to listOf(REPEATED_CHARACTER),
        "Éola#73fim" to listOf(MISSING_UPPERCASE),
        "Bola#٧٣fim" to listOf(MISSING_DIGIT),
        // Nove caracteres: o emoji ocupa duas posições, mas a pessoa digitou um só.
        "Bola#73f😀" to listOf(TOO_SHORT),
    )

    private val accepted = listOf("Bola#73fim", "Aa#73bcdef", "Bolaé#73 fim", "Bola73fim😀")

    @Test
    fun `refuses a password naming only what is missing`() {
        refused.forEach { (password, codes) ->
            assertEquals(Rejected(codes.map { Violation(AccountField.PASSWORD, it) }), Password.check(password), password)
        }
    }

    @Test
    fun `accepts every password that follows the rule`() {
        accepted.forEach { assertEquals(emptyList<Violation>(), Password.check(it).violations, it) }
    }

    @Test
    fun `an accented letter is the same password however the device writes it`() {
        val composed = accepted("Bolaé#73 fim")
        val decomposed = accepted("Bolaé#73 fim")
        assertArrayEquals(composed.toByteArray(), decomposed.toByteArray())
    }

    @Test
    fun `never shows itself as text`() {
        assertFalse(accepted("Bola#73fim").toString().contains("Bola"))
    }

    private fun accepted(text: String) = (Password.check(text) as Accepted).value
}

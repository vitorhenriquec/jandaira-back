package jandaira.accounts.domain

import jandaira.accounts.domain.ViolationCode.INVALID_CHARACTER
import jandaira.accounts.domain.ViolationCode.REQUIRED
import jandaira.accounts.domain.ViolationCode.TOO_LONG
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PersonNameTest {
    @Test
    fun `loses the spaces around it and keeps the ones inside`() {
        assertEquals("Ana de Souza", accepted("  Ana de Souza ").value)
    }

    @Test
    fun `refuses an empty name`() {
        listOf("", "   ").forEach { assertRefused(REQUIRED, it) }
    }

    @Test
    fun `refuses more than 120 characters`() {
        assertEquals(120, accepted("é".repeat(120)).value.length)
        assertRefused(TOO_LONG, "é".repeat(121))
    }

    @Test
    fun `refuses characters the database cannot keep`() {
        listOf("Ana\u0000Souza", "Ana\nSouza", "Ana\uD800Souza").forEach { assertRefused(INVALID_CHARACTER, it) }
    }

    private fun accepted(text: String) = (PersonName.check(text) as Accepted).value

    private fun assertRefused(code: ViolationCode, text: String) =
        assertEquals(Rejected(listOf(Violation(AccountField.NAME, code))), PersonName.check(text), text)
}

package jandaira.accounts.domain

import jandaira.accounts.domain.ViolationCode.INCOMPLETE
import jandaira.accounts.domain.ViolationCode.INVALID_CHARACTER
import jandaira.accounts.domain.ViolationCode.REQUIRED
import jandaira.accounts.domain.ViolationCode.TOO_LONG
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EmailTest {
    @Test
    fun `is kept in lowercase and without spaces around it`() {
        assertEquals("ana@exemplo.com", accepted(" Ana@Exemplo.COM ").value)
    }

    @Test
    fun `an accented letter is the same address however the device writes it`() {
        assertEquals(accepted("jos\u00E9@exemplo.com").value, accepted("jose\u0301@exemplo.com").value)
    }

    @Test
    fun `an address that is refused is written the same way too`() {
        assertEquals("ana@exemplo", normalizeEmail(" ANA@Exemplo "))
        assertEquals(accepted(" Ana@Exemplo.COM ").value, normalizeEmail(" Ana@Exemplo.COM "))
    }

    @Test
    fun `refuses an empty or incomplete address`() {
        listOf("", "   ").forEach { assertRefused(REQUIRED, it) }
        listOf("ana", "ana@", "ana@exemplo", "@exemplo.com", "ana@exemplo.", "ana silva@exemplo.com", "a@b@c.com")
            .forEach { assertRefused(INCOMPLETE, it) }
    }

    @Test
    fun `refuses more than 254 characters`() {
        val domain = "@exemplo.com"
        assertEquals(254, accepted("a".repeat(254 - domain.length) + domain).value.length)
        assertRefused(TOO_LONG, "a".repeat(255 - domain.length) + domain)
    }

    @Test
    fun `refuses characters the database cannot keep`() {
        listOf("a\u0000na@exemplo.com", "a\uD800na@exemplo.com").forEach { assertRefused(INVALID_CHARACTER, it) }
    }

    @Test
    fun `never shows itself as text`() {
        assertEquals("Email(***)", accepted("ana@exemplo.com").toString())
    }

    private fun accepted(text: String) = (Email.check(text) as Accepted).value

    private fun assertRefused(code: ViolationCode, text: String) =
        assertEquals(Rejected(listOf(Violation(AccountField.EMAIL, code))), Email.check(text), text)
}

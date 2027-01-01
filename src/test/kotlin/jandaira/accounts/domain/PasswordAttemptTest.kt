package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PasswordAttemptTest {
    @Test
    fun `accepts anything, because the rule is not checked when signing in`() {
        listOf("", "curta", "aaaaaaaaaa").forEach {
            assertArrayEquals(it.toByteArray(), PasswordAttempt(it).toByteArray())
        }
    }

    @Test
    fun `an accented letter is the same password however the device writes it`() {
        val created = (Password.check("Bolaé#73 fim") as Accepted).value
        assertArrayEquals(created.toByteArray(), PasswordAttempt("Bolaé#73 fim").toByteArray())
    }

    @Test
    fun `never shows itself as text`() {
        assertEquals("PasswordAttempt(***)", PasswordAttempt("Bola#73fim").toString())
    }
}

package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RequestPasswordResetCodeTest {
    private val accounts = InMemoryAccounts()
    private val requests = InMemoryPasswordResetRequests()
    private val events = InMemoryAccountEvents()
    private val clock = ManualClock()
    private val requestPasswordResetCode = RequestPasswordResetCode(accounts, requests, events, clock)

    @Test
    fun `an e-mail with an account records the request and the event, with only the id of the request`() {
        val ana = checkNotNull(accounts.add(name("Ana"), email("ana@exemplo.com"), PasswordHash("x")))

        assertEquals(emptyList<Violation>(), requestPasswordResetCode.execute(" Ana@Exemplo.com "))

        val request = requests.rows.single()
        assertEquals("ana@exemplo.com", request.email)
        assertEquals(ana, request.account)
        assertEquals(clock.instant(), request.requestedAt)
        assertEquals(listOf(request.id), events.passwordResetsRequested)
    }

    @Test
    fun `an e-mail without an account records the request and the event the same way`() {
        assertEquals(emptyList<Violation>(), requestPasswordResetCode.execute("bia@exemplo.com"))

        val request = requests.rows.single()
        assertEquals("bia@exemplo.com", request.email)
        assertNull(request.account)
        assertEquals(listOf(request.id), events.passwordResetsRequested)
    }

    @Test
    fun `a malformed e-mail is refused like in the sign-up, and nothing is recorded`() {
        assertEquals(
            listOf(Violation(AccountField.EMAIL, ViolationCode.INCOMPLETE)),
            requestPasswordResetCode.execute("ana@exemplo"),
        )
        assertEquals(listOf(Violation(AccountField.EMAIL, ViolationCode.REQUIRED)), requestPasswordResetCode.execute(""))

        assertTrue(requests.rows.isEmpty())
        assertTrue(events.passwordResetsRequested.isEmpty())
    }

    private fun name(text: String) = (PersonName.check(text) as Accepted).value

    private fun email(text: String) = (Email.check(text) as Accepted).value
}

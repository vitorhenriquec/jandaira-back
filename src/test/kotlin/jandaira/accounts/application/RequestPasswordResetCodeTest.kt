package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.ResetCodeLimit
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

private const val BIA = "bia@exemplo.com"

class RequestPasswordResetCodeTest {
    private val accounts = InMemoryAccounts()
    private val requests = InMemoryPasswordResetRequests()
    private val events = InMemoryAccountEvents()
    private val clock = ManualClock()
    private val requestPasswordResetCode = RequestPasswordResetCode(accounts, requests, events, clock)

    @Test
    fun `an e-mail with an account records the request and the event, with only the id of the request`() {
        val ana = checkNotNull(accounts.add(name("Ana"), email("ana@exemplo.com"), PasswordHash("x")))

        assertEquals(ResetCodeRequestResult.Accepted, requestPasswordResetCode.execute(" Ana@Exemplo.com ", SCHOOL_NETWORK))

        val request = requests.rows.single()
        assertEquals("ana@exemplo.com", request.email)
        assertEquals(SCHOOL_NETWORK, request.network)
        assertEquals(ana, request.account)
        assertEquals(clock.instant(), request.requestedAt)
        assertEquals(listOf(request.id), events.passwordResetsRequested)
    }

    @Test
    fun `an e-mail without an account records the request and the event the same way`() {
        assertEquals(ResetCodeRequestResult.Accepted, requestPasswordResetCode.execute("bia@exemplo.com", SCHOOL_NETWORK))

        val request = requests.rows.single()
        assertEquals("bia@exemplo.com", request.email)
        assertNull(request.account)
        assertEquals(listOf(request.id), events.passwordResetsRequested)
    }

    @Test
    fun `a malformed e-mail is refused like in the sign-up, and nothing is recorded`() {
        assertEquals(
            listOf(Violation(AccountField.EMAIL, ViolationCode.INCOMPLETE)),
            violationsOf("ana@exemplo"),
        )
        assertEquals(listOf(Violation(AccountField.EMAIL, ViolationCode.REQUIRED)), violationsOf(""))

        assertTrue(requests.rows.isEmpty())
        assertTrue(events.passwordResetsRequested.isEmpty())
    }

    @Test
    fun `the network and the e-mail are locked before anything is read`() {
        accept()

        assertEquals("lock network and $BIA", requests.calls.first())
        assertEquals(1, requests.calls.count { it.startsWith("lock") })
    }

    @Test
    fun `another request 20 seconds later waits the rest of the minute, and records nothing`() {
        accept()
        clock.advance(Duration.ofSeconds(20))

        assertMustWait(Duration.ofSeconds(40), ResetCodeLimit.MINUTE)

        assertEquals(1, requests.rows.size)
        assertEquals(1, events.passwordResetsRequested.size)
        clock.advance(Duration.ofSeconds(40))
        accept()
    }

    @Test
    fun `the sixth request in an hour waits for the first to complete the hour`() {
        repeat(5) {
            accept()
            clock.advance(Duration.ofMinutes(2))
        }

        assertMustWait(Duration.ofMinutes(50), ResetCodeLimit.EMAIL)
    }

    @Test
    fun `the eleventh request in a day waits for the first to complete the day`() {
        repeat(10) {
            accept()
            clock.advance(Duration.ofMinutes(15))
        }

        assertMustWait(Duration.ofHours(24) - Duration.ofMinutes(150), ResetCodeLimit.EMAIL)
    }

    @Test
    fun `60 requests of the same network in an hour, with any e-mail, refuse the next one only there`() {
        repeat(60) { accept("ana$it@exemplo.com") }
        clock.advance(Duration.ofMinutes(10))

        assertMustWait(Duration.ofMinutes(50), ResetCodeLimit.NETWORK)
        accept(network = ClientNetwork(byteArrayOf(10, 0, 0, 2)))
    }

    @Test
    fun `with more than one limit, the longest wait is the one told, with its reason`() {
        repeat(59) { accept("ana$it@exemplo.com") }
        accept()

        assertMustWait(Duration.ofHours(1), ResetCodeLimit.NETWORK)

        clock.advance(Duration.ofMinutes(59).plusSeconds(30))
        accept(network = ClientNetwork(byteArrayOf(10, 0, 0, 2)))
        // Faltam 30 s para a rede e 1 minuto para o e-mail.
        assertMustWait(Duration.ofMinutes(1), ResetCodeLimit.MINUTE)
    }

    private fun accept(email: String = BIA, network: ClientNetwork = SCHOOL_NETWORK) =
        assertEquals(ResetCodeRequestResult.Accepted, requestPasswordResetCode.execute(email, network))

    private fun assertMustWait(remaining: Duration, limit: ResetCodeLimit) {
        val result = requestPasswordResetCode.execute(BIA, SCHOOL_NETWORK) as ResetCodeRequestResult.MustWait
        assertEquals(remaining to limit, result.remaining to result.limit)
    }

    private fun violationsOf(email: String) =
        (requestPasswordResetCode.execute(email, SCHOOL_NETWORK) as ResetCodeRequestResult.Refused).violations

    private fun name(text: String) = (PersonName.check(text) as Accepted).value

    private fun email(text: String) = (Email.check(text) as Accepted).value
}

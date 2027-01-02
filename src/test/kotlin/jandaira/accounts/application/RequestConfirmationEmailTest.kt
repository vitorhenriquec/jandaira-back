package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Session
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"

class RequestConfirmationEmailTest {
    private val clock = ManualClock()
    private val requests = InMemoryConfirmationRequests()
    private val events = InMemoryAccountEvents()
    private val requestConfirmationEmail = RequestConfirmationEmail(requests, events, clock)
    private val ana = Session(AccountId(UUID.randomUUID()), "Ana", EMAIL, isEmailConfirmed = false)

    @Test
    fun `a first request counts and asks for the message, under the lock`() {
        assertEquals(ConfirmationRequestResult.Accepted, requestConfirmationEmail.execute(ana))

        assertEquals(listOf(clock.instant()), requests.byEmail[EMAIL])
        assertEquals(listOf(ana.accountId), events.confirmationsRequested)
        assertEquals(1, requests.locks)
    }

    @Test
    fun `a second request in less than 1 minute waits what is left of the minute`() {
        requestConfirmationEmail.execute(ana)
        clock.advance(Duration.ofSeconds(30))

        assertWait(Duration.ofSeconds(30))
        clock.advance(Duration.ofSeconds(30))
        assertEquals(ConfirmationRequestResult.Accepted, requestConfirmationEmail.execute(ana))
    }

    @Test
    fun `the request of the sign-up also counts`() {
        requests.add(EMAIL, clock.instant())
        clock.advance(Duration.ofSeconds(20))

        assertWait(Duration.ofSeconds(40))
    }

    @Test
    fun `a sixth request in 1 hour waits what is left to complete the hour`() {
        repeat(5) { acceptOneMinuteLater() }
        clock.advance(Duration.ofMinutes(1))

        // O primeiro dos cinco foi 5 minutos atrás.
        assertWait(Duration.ofMinutes(55))
    }

    @Test
    fun `an eleventh request in 1 day waits what is left to complete the day`() {
        repeat(5) { acceptOneMinuteLater() }
        clock.advance(Duration.ofHours(1))
        repeat(5) { acceptOneMinuteLater() }
        clock.advance(Duration.ofMinutes(1))

        // O limite da hora também barra, por 55 minutos; vale a espera maior, a do dia, que começou 70 minutos atrás.
        assertWait(Duration.ofDays(1).minusMinutes(70))
    }

    @Test
    fun `a refused request does not count`() {
        requestConfirmationEmail.execute(ana)
        repeat(3) {
            clock.advance(Duration.ofSeconds(15))
            requestConfirmationEmail.execute(ana)
        }

        assertEquals(1, requests.byEmail.getValue(EMAIL).size)
        assertEquals(1, events.confirmationsRequested.size)
        clock.advance(Duration.ofSeconds(15))
        assertEquals(ConfirmationRequestResult.Accepted, requestConfirmationEmail.execute(ana))
    }

    @Test
    fun `an e-mail already confirmed asks for nothing and does not count`() {
        val confirmed = Session(ana.accountId, ana.accountName, EMAIL, isEmailConfirmed = true)

        assertEquals(ConfirmationRequestResult.AlreadyConfirmed, requestConfirmationEmail.execute(confirmed))

        assertTrue(requests.byEmail.isEmpty())
        assertTrue(events.confirmationsRequested.isEmpty())
    }

    @Test
    fun `the requests of another e-mail do not count`() {
        requests.add("bia@exemplo.com", clock.instant())

        assertEquals(ConfirmationRequestResult.Accepted, requestConfirmationEmail.execute(ana))
    }

    private fun acceptOneMinuteLater() {
        clock.advance(Duration.ofMinutes(1))
        assertEquals(ConfirmationRequestResult.Accepted, requestConfirmationEmail.execute(ana))
    }

    private fun assertWait(expected: Duration) {
        val before = requests.byEmail[EMAIL].orEmpty().size
        val result = requestConfirmationEmail.execute(ana) as ConfirmationRequestResult.MustWait
        assertEquals(expected, result.remaining)
        assertEquals(before, requests.byEmail[EMAIL].orEmpty().size, "a recusa não conta")
    }
}

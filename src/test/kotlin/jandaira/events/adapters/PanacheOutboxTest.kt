package jandaira.events.adapters

import io.quarkus.narayana.jta.QuarkusTransaction
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.application.CreateAccount
import jandaira.accounts.application.SCHOOL_NETWORK
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.events.application.ClaimedEvent
import jandaira.events.application.PendingEvents
import jandaira.events.application.Outbox
import jandaira.eventually
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TEST_TYPE = "test.skip-locked"

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PanacheOutboxTest {
    @Inject
    lateinit var outbox: Outbox

    @Inject
    lateinit var pendingEvents: PendingEvents

    @Inject
    lateinit var createAccount: CreateAccount

    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Test
    fun `the event and the account are written in the same transaction`() {
        val email = newEmail()
        val eventsBefore = events.countEvents()

        assertThrows(IllegalStateException::class.java) {
            QuarkusTransaction.requiringNew().run {
                createAccount.execute("Ana", email, "Bola#73fim", SCHOOL_NETWORK, null)
                error("falha depois do cadastro, antes do fim da transação")
            }
        }

        assertEquals(0, accounts.countAccountsWith(email))
        assertEquals(eventsBefore, events.countEvents())
    }

    @Test
    fun `a repeated e-mail records no event`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val eventsBefore = events.countEvents()

        createAccount(email = email).then().statusCode(409)

        assertEquals(eventsBefore, events.countEvents())
        assertEquals(1, events.eventsOf(email).size)
    }

    @Test
    fun `a claimed event is not claimed again while the lease lasts, and comes back when it ends`() {
        val (event) = claimFreshEvents(1, Duration.ofMinutes(2))
        assertEquals(1, event.attempt)

        assertTrue(pendingEvents.claimDue(1_000, Duration.ofMinutes(2)).none { it.event.id == event.event.id })

        pendingEvents.retryLater(event.event.id, Duration.ZERO)
        val again = eventually("o evento voltar") {
            pendingEvents.claimDue(1_000, Duration.ofMinutes(2)).singleOrNull { it.event.id == event.event.id }
        }
        assertEquals(2, again.attempt)
    }

    @Test
    fun `a later attempt waits in the database clock, and a handled event is never claimed again`() {
        val (event) = claimFreshEvents(1, Duration.ofMinutes(2))
        val before = events.now()

        pendingEvents.retryLater(event.event.id, Duration.ofSeconds(30))
        val row = events.row(event.event.id)
        assertTrue(row.nextAttemptAt >= before.plusSeconds(30), "próxima tentativa em ${row.nextAttemptAt}, antes de $before + 30 s")

        pendingEvents.retryLater(event.event.id, Duration.ZERO)
        pendingEvents.markHandled(event.event.id, Instant.parse("2026-12-17T12:00:00Z"))
        assertEquals(Instant.parse("2026-12-17T12:00:00Z"), events.row(event.event.id).handledAt)
        Thread.sleep(1_000)
        assertTrue(pendingEvents.claimDue(1_000, Duration.ofMinutes(2)).none { it.event.id == event.event.id })
    }

    @Test
    fun `events locked by one worker are skipped by another, which does not wait`() {
        val mine = List(2) { UUID.randomUUID() }
        QuarkusTransaction.requiringNew().run { mine.forEach { outbox.record(TEST_TYPE, it, it) } }
        events.lockingEventsOf(mine) { locked ->
            val started = System.nanoTime()
            val seenBySecond = pendingEvents.claimDue(1_000, Duration.ofMinutes(2)).map { it.event.id }
            val waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

            assertTrue(waited < 5_000, "o segundo worker esperou $waited ms pela trava")
            assertTrue(seenBySecond.none { it in locked }, "o segundo worker pegou eventos travados")
        }
    }

    @AfterEach
    fun forgetTestEvents() {
        events.deleteEventsOfType(TEST_TYPE)
    }

    // O worker de verdade também lê a outbox e pode tomar os eventos antes do teste: tenta com eventos novos.
    private fun claimFreshEvents(count: Int, lease: Duration): List<ClaimedEvent> {
        repeat(5) {
            val mine = List(count) { UUID.randomUUID() }
            QuarkusTransaction.requiringNew().run { mine.forEach { outbox.record(TEST_TYPE, it, it) } }
            val claimed = pendingEvents.claimDue(1_000, lease).filter { it.event.itemId in mine }
            if (claimed.size == count) return claimed
        }
        error("o worker tomou os eventos antes do teste, cinco vezes seguidas")
    }
}

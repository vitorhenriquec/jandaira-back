package jandaira.events.adapters

import io.quarkus.narayana.jta.QuarkusTransaction
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.application.CreateAccount
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.events.application.Event
import jandaira.events.application.PendingEvents
import jandaira.events.application.Outbox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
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
                createAccount.execute("Ana", email, "Bola#73fim", null)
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
    fun `events locked by one worker are skipped by another, which does not wait`() {
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        Executors.newFixedThreadPool(2).use { pool ->
            val firstWorker = pool.submit<List<UUID>> {
                QuarkusTransaction.requiringNew().call {
                    // O worker de verdade também lê a outbox: o teste tenta até travar eventos próprios.
                    val ids = lockFreshEvents()
                    locked.countDown()
                    release.await(30, TimeUnit.SECONDS)
                    ids.forEach { pendingEvents.markPublished(it, Instant.now()) }
                    ids
                }
            }
            assertTrue(locked.await(30, TimeUnit.SECONDS), "o primeiro worker não travou os eventos")
            val started = System.nanoTime()
            val secondWorker = pool.submit<List<UUID>> {
                QuarkusTransaction.requiringNew().call { pendingEvents.lockOldest(1_000).map(Event::id) }
            }

            val seenBySecond = secondWorker.get(10, TimeUnit.SECONDS)
            val waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            release.countDown()
            val lockedByFirst = firstWorker.get(10, TimeUnit.SECONDS)

            assertTrue(waited < 5_000, "o segundo worker esperou $waited ms pela trava")
            assertTrue(seenBySecond.none { it in lockedByFirst }, "o segundo worker pegou eventos travados")
        }
    }

    private fun lockFreshEvents(): List<UUID> {
        repeat(5) {
            val mine = List(2) { UUID.randomUUID() }
            QuarkusTransaction.requiringNew().run { mine.forEach { outbox.record(TEST_TYPE, it, it) } }
            val locked = pendingEvents.lockOldest(1_000).filter { it.itemId in mine }.map(Event::id)
            if (locked.size == mine.size) return locked
        }
        error("o worker publicou os eventos antes de o teste travá-los, cinco vezes seguidas")
    }
}

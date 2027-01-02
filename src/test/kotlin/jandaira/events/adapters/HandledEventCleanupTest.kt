package jandaira.events.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.ManualClock
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.eventually
import jandaira.worker.CleanupWorker
import jandaira.worker.ExpiredData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class HandledEventCleanupTest {
    @Inject
    lateinit var worker: CleanupWorker

    @Inject
    lateinit var expiredData: ExpiredData

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @AfterEach
    fun forgetTestEvents() {
        events.deleteEventsOfType("test.cleanup")
    }

    @Test
    fun `AD-34 only the event handled more than 14 days ago leaves, and the one never handled stays at any age`() {
        val now = clock.instant()
        val created = now - Duration.ofDays(60)
        val kept = listOf(null, now - Duration.ofDays(13), now - Duration.ofDays(14)).map { expiredData.event(created, it) }
        val expired = expiredData.event(created, now - Duration.ofDays(15))

        worker.cleanExpired()

        assertEquals(kept, expiredData.remaining("events.outbox", kept + expired))
    }

    @Test
    fun `AD-34 handling again the confirmations left after the cleanup sends no other message`() {
        val mailbox = Mailbox()
        val (old, recent) = List(2) {
            clock.advance(Duration.ofDays(8))
            val email = newEmail()
            createAccount(email = email).then().statusCode(201)
            eventually("tratar o evento") { events.eventsOf(email).single().handledAt }
            email
        }
        clock.advance(Duration.ofDays(7))

        worker.cleanExpired()
        assertTrue(events.eventsOf(old).isEmpty())
        events.markAsPending(events.eventsOf(recent).single().id)
        val again = eventually("tratar de novo") { events.eventsOf(recent).single().takeIf { it.handledAt != null } }

        assertEquals(2, again.attempts)
        assertEquals(listOf(1, 1), listOf(old, recent).map(mailbox::count))
    }
}

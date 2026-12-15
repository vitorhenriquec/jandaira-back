package jandaira.events.application

import jandaira.accounts.ManualClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class PublishPendingEventsTest {
    private val pendingEvents = InMemoryPendingEvents()
    private val publisher = RecordingPublisher()
    private val clock = ManualClock()
    private val publishPendingEvents = PublishPendingEvents(pendingEvents, publisher, clock)

    @Test
    fun `publishes the pending events from the oldest and marks each one as published`() {
        val events = List(3) { pendingEvents.add() }

        assertEquals(3, publishPendingEvents.execute())

        assertEquals(events, publisher.published)
        assertEquals(events.associate { it.id to clock.instant() }, pendingEvents.publishedAt)
    }

    @Test
    fun `an event the stream did not confirm stays pending, with the ones after it, for the next round`() {
        val (first, refused, last) = List(3) { pendingEvents.add() }
        publisher.refusing += refused.id

        assertEquals(1, publishPendingEvents.execute())
        assertEquals(setOf(first.id), pendingEvents.publishedAt.keys)

        publisher.refusing.clear()
        assertEquals(2, publishPendingEvents.execute())
        assertEquals(listOf(first, refused, last), publisher.published)
        assertEquals(setOf(first.id, refused.id, last.id), pendingEvents.publishedAt.keys)
    }

    @Test
    fun `nothing pending publishes nothing`() {
        assertEquals(0, publishPendingEvents.execute())
        assertEquals(emptyList<Event>(), publisher.published)
    }
}

private class InMemoryPendingEvents : PendingEvents {
    private val events = mutableListOf<Event>()
    val publishedAt = mutableMapOf<UUID, Instant>()

    fun add(): Event {
        val account = UUID.randomUUID()
        return Event(UUID.randomUUID(), "accounts.confirmation-requested", account, account).also { events += it }
    }

    override fun lockOldest(limit: Int) = events.filter { it.id !in publishedAt }.take(limit)

    override fun markPublished(id: UUID, at: Instant) {
        publishedAt[id] = at
    }
}

private class RecordingPublisher : EventPublisher {
    val published = mutableListOf<Event>()
    val refusing = mutableSetOf<UUID>()

    override fun publish(event: Event): Boolean {
        if (event.id in refusing) return false
        published += event
        return true
    }
}

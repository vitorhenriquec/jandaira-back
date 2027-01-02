package jandaira.events.application

import jandaira.accounts.ManualClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val EMAIL = "accounts.confirmation-requested"

class HandlePendingEventsTest {
    private val pendingEvents = InMemoryPendingEvents()
    private val emailHandler = RecordingHandler(EMAIL)
    private val clock = ManualClock()
    private val handlePendingEvents = HandlePendingEvents(pendingEvents, listOf(emailHandler), clock)

    @Test
    fun `hands each due event to the handler of its type and marks it as handled`() {
        val events = List(3) { pendingEvents.add(EMAIL) }

        assertEquals(Round(claimed = 3, retries = emptyList()), handlePendingEvents.execute())

        assertEquals(events, emailHandler.handled)
        assertEquals(events.associate { it.id to clock.instant() }, pendingEvents.handledAt)
    }

    @Test
    fun `claims the events for longer than an e-mail server may take, so no other worker takes them meanwhile`() {
        pendingEvents.add(EMAIL)

        handlePendingEvents.execute()

        assertEquals(listOf(Duration.ofMinutes(2)), pendingEvents.leases)
    }

    @Test
    fun `an event whose handler fails is tried again later, waiting longer after each attempt, and the others go on`() {
        val (first, failing, last) = List(3) { pendingEvents.add(EMAIL) }
        emailHandler.failing += failing.id

        val rounds = List(2) { handlePendingEvents.execute() }

        val refused = IllegalStateException::class.java.name
        assertEquals(listOf(Retry(EMAIL, refused, Duration.ofSeconds(1))), rounds[0].retries)
        assertEquals(listOf(Retry(EMAIL, refused, Duration.ofSeconds(2))), rounds[1].retries)
        assertEquals(setOf(first.id, last.id), pendingEvents.handledAt.keys)
        assertEquals(listOf(failing.id to Duration.ofSeconds(1), failing.id to Duration.ofSeconds(2)), pendingEvents.retries)
    }

    @Test
    fun `an event nobody handles is kept and tried again, so a later version can handle it`() {
        val unknown = pendingEvents.add("lessons.unknown")

        handlePendingEvents.execute()

        assertEquals(emptyMap<UUID, Instant>(), pendingEvents.handledAt)
        assertEquals(listOf(unknown.id to Duration.ofSeconds(1)), pendingEvents.retries)
    }

    @Test
    fun `nothing due handles nothing`() {
        assertEquals(Round(claimed = 0, retries = emptyList()), handlePendingEvents.execute())
        assertEquals(emptyList<Event>(), emailHandler.handled)
    }
}

/** Uma outbox na memória: todo evento não tratado está sempre vencido, e a posse não expira. */
private class InMemoryPendingEvents : PendingEvents {
    private val events = mutableListOf<Event>()
    private val attempts = mutableMapOf<UUID, Int>()
    val handledAt = mutableMapOf<UUID, Instant>()
    val retries = mutableListOf<Pair<UUID, Duration>>()
    val leases = mutableListOf<Duration>()

    fun add(type: String): Event {
        val item = UUID.randomUUID()
        return Event(UUID.randomUUID(), type, item, item).also { events += it }
    }

    override fun claimDue(limit: Int, lease: Duration): List<ClaimedEvent> {
        leases += lease
        return events.filter { it.id !in handledAt }.take(limit).map {
            val attempt = attempts.merge(it.id, 1, Int::plus)!!
            ClaimedEvent(it, attempt)
        }
    }

    override fun markHandled(id: UUID, at: Instant) {
        handledAt[id] = at
    }

    override fun retryLater(id: UUID, delay: Duration) {
        retries += id to delay
    }
}

private class RecordingHandler(override val type: String) : EventHandler {
    val handled = mutableListOf<Event>()
    val failing = mutableSetOf<UUID>()

    override fun handle(event: Event) {
        check(event.id !in failing) { "o servidor de e-mail recusou" }
        handled += event
    }
}

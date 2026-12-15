package jandaira.events.application

import java.time.Instant
import java.util.UUID

/** Eventos da outbox que o JetStream ainda não confirmou. */
interface PendingEvents {
    /** Os mais velhos primeiro, travados até o fim da transação. Os que outro worker já travou ficam de fora. */
    fun lockOldest(limit: Int): List<Event>

    fun markPublished(id: UUID, at: Instant)
}

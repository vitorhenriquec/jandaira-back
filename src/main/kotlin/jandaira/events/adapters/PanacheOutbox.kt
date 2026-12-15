package jandaira.events.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.LockModeType
import jandaira.events.application.Event
import jandaira.events.application.Outbox
import jandaira.events.application.PendingEvents
import java.time.Instant
import java.util.UUID

private const val LOCK_TIMEOUT_HINT = "jakarta.persistence.lock.timeout"

// No PostgreSQL, vira FOR UPDATE SKIP LOCKED, sem SQL nativo: dois workers nunca publicam o mesmo evento ao mesmo tempo.
private const val SKIP_LOCKED = -2

private val OLDEST_FIRST = Sort.ascending("id")

@ApplicationScoped
class PanacheOutbox(private val entities: OutboxEntities) : Outbox, PendingEvents {
    override fun record(type: String, itemId: UUID, actorId: UUID) =
        entities.persist(OutboxEntity(type, itemId, actorId))

    override fun lockOldest(limit: Int): List<Event> =
        entities.find("publishedAt is null", OLDEST_FIRST)
            .withLock(LockModeType.PESSIMISTIC_WRITE)
            .withHint(LOCK_TIMEOUT_HINT, SKIP_LOCKED)
            .page(0, limit)
            .list()
            .map(::toEvent)

    override fun markPublished(id: UUID, at: Instant) {
        entities.update("publishedAt = ?1 where id = ?2", at, id)
    }

    private fun toEvent(entity: OutboxEntity) =
        Event(checkNotNull(entity.id), entity.type, entity.itemId, entity.actorId)
}

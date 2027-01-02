package jandaira.events.adapters

import io.quarkus.narayana.jta.QuarkusTransaction
import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.LockModeType
import jandaira.events.application.ClaimedEvent
import jandaira.events.application.Event
import jandaira.events.application.Outbox
import jandaira.events.application.PendingEvents
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val LOCK_TIMEOUT_HINT = "jakarta.persistence.lock.timeout"

// No PostgreSQL, vira FOR UPDATE SKIP LOCKED, sem SQL nativo: dois workers nunca tomam o mesmo evento.
private const val SKIP_LOCKED = -2

private val OLDEST_FIRST = Sort.ascending("id")

// Os prazos usam a hora do banco (current_timestamp), a mesma da linha nova: são operação, não regra de negócio.
private const val DUE = "handledAt is null and nextAttemptAt <= current_timestamp"
private const val POSTPONE = "nextAttemptAt = current_timestamp + ?1 second"
private const val CLAIM = "attempts = attempts + 1, $POSTPONE"

@ApplicationScoped
class PanacheOutbox(private val entities: OutboxEntities) : Outbox, PendingEvents {
    override fun record(type: String, itemId: UUID, actorId: UUID) =
        entities.persist(OutboxEntity(type, itemId, actorId))

    // Trava, adia e devolve numa transação curta: o prazo de posse guarda os eventos depois que a trava solta.
    override fun claimDue(limit: Int, lease: Duration): List<ClaimedEvent> =
        QuarkusTransaction.requiringNew().call {
            val due = entities.find(DUE, OLDEST_FIRST)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .withHint(LOCK_TIMEOUT_HINT, SKIP_LOCKED)
                .page(0, limit)
                .list()
            if (due.isNotEmpty()) entities.update("$CLAIM where id in ?2", lease.seconds, due.map { checkNotNull(it.id) })
            due.map { ClaimedEvent(toEvent(it), it.attempts + 1) }
        }

    override fun markHandled(id: UUID, at: Instant) {
        QuarkusTransaction.requiringNew().run { entities.update("handledAt = ?1 where id = ?2", at, id) }
    }

    override fun retryLater(id: UUID, delay: Duration) {
        QuarkusTransaction.requiringNew().run { entities.update("$POSTPONE where id = ?2", delay.seconds, id) }
    }

    private fun toEvent(entity: OutboxEntity) =
        Event(checkNotNull(entity.id), entity.type, entity.itemId, entity.actorId)
}

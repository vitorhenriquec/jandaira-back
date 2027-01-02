package jandaira.events.adapters

import jakarta.inject.Singleton
import jandaira.events.application.HANDLED_EVENT_RETENTION
import jandaira.worker.Cleanup
import jandaira.worker.cleanInBatches
import java.time.Instant

/** O evento não tratado tem `handledAt` nulo, que a condição nunca alcança: ele fica, de qualquer idade. */
@Singleton
class HandledEventCleanup(private val entities: OutboxEntities) : Cleanup {
    override val dataType = "eventos tratados"

    override fun run(now: Instant) = entities.cleanInBatches("handledAt < ?1", now - HANDLED_EVENT_RETENTION) { rows ->
        entities.delete("id in ?1", rows.map { it.id })
    }
}

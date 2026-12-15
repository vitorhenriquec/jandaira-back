package jandaira.events.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock

private const val BATCH_SIZE = 100

@ApplicationScoped
class PublishPendingEvents(
    private val pendingEvents: PendingEvents,
    private val publisher: EventPublisher,
    private val clock: Clock,
) {
    /**
     * Publica os pendentes em ordem e marca cada um só depois da confirmação. Na primeira recusa, para: o resto
     * sai na próxima rodada, na mesma ordem. Devolve quantos saíram.
     */
    @Transactional
    fun execute(): Int {
        val published = pendingEvents.lockOldest(BATCH_SIZE).takeWhile(publisher::publish)
        published.forEach { pendingEvents.markPublished(it.id, clock.instant()) }
        return published.size
    }
}

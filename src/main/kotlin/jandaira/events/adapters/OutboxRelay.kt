package jandaira.events.adapters

import io.quarkus.scheduler.Scheduled
import jakarta.enterprise.context.ApplicationScoped
import jandaira.events.application.PublishPendingEvents
import jandaira.worker.OutageLog
import jandaira.worker.WorkerMode
import org.jboss.logging.Logger

/** No worker, leva os eventos da outbox ao NATS a cada segundo. Uma rodada que demora faz a seguinte esperar. */
@ApplicationScoped
class OutboxRelay(private val jetStream: JetStreamEvents, private val publishPendingEvents: PublishPendingEvents) {
    private val outage = OutageLog(Logger.getLogger(OutboxRelay::class.java), "PostgreSQL, para a outbox,")

    @Scheduled(
        every = "1s",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
        skipExecutionIf = WorkerMode.Disabled::class,
    )
    fun relay() {
        if (!jetStream.prepareStream()) return
        // Sem o banco, um aviso só, e não a pilha do erro a cada segundo.
        try {
            publishPendingEvents.execute()
            outage.succeeded()
        } catch (error: Exception) {
            outage.failed(error)
        }
    }
}

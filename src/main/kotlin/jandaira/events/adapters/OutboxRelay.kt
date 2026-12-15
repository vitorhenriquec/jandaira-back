package jandaira.events.adapters

import io.quarkus.scheduler.Scheduled
import jakarta.enterprise.context.ApplicationScoped
import jandaira.events.application.PublishPendingEvents
import jandaira.worker.WorkerMode

/** No worker, leva os eventos da outbox ao NATS a cada segundo. Uma rodada que demora faz a seguinte esperar. */
@ApplicationScoped
class OutboxRelay(private val jetStream: JetStreamEvents, private val publishPendingEvents: PublishPendingEvents) {
    @Scheduled(
        every = "1s",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
        skipExecutionIf = WorkerMode.Disabled::class,
    )
    fun relay() {
        if (jetStream.prepareStream()) publishPendingEvents.execute()
    }
}

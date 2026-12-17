package jandaira.events.adapters

import io.quarkus.arc.All
import io.quarkus.scheduler.Scheduled
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.inject.Produces
import jakarta.inject.Singleton
import jandaira.events.application.EventHandler
import jandaira.events.application.HandlePendingEvents
import jandaira.events.application.PendingEvents
import jandaira.worker.OutageLog
import jandaira.worker.WorkerMode
import org.jboss.logging.Logger
import java.time.Clock

/** No worker, trata os eventos vencidos da outbox a cada segundo. Uma rodada que demora faz a seguinte esperar. */
@ApplicationScoped
class EventWorker(private val handlePendingEvents: HandlePendingEvents) {
    private val log = Logger.getLogger(EventWorker::class.java)
    private val outage = OutageLog(log, "PostgreSQL, para a outbox,")

    @Scheduled(
        every = "1s",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
        skipExecutionIf = WorkerMode.Disabled::class,
    )
    fun handleDue() {
        // Sem o banco, um aviso só, e não a pilha do erro a cada segundo.
        try {
            handlePendingEvents.execute().retries.forEach {
                log.warnf("O evento %s não foi tratado (%s); nova tentativa em %d s", it.eventType, it.errorType, it.delay.seconds)
            }
            outage.succeeded()
        } catch (error: Exception) {
            outage.failed(error)
        }
    }
}

/** Junta os tratadores de todos os módulos ao caso de uso, que não conhece o CDI. */
@Singleton
class HandlePendingEventsProducer {
    @Produces
    @Singleton
    fun handlePendingEvents(pendingEvents: PendingEvents, @All handlers: MutableList<EventHandler>, clock: Clock) =
        HandlePendingEvents(pendingEvents, handlers, clock)
}

package jandaira.worker

import io.quarkus.scheduler.Scheduled
import io.quarkus.scheduler.ScheduledExecution
import jakarta.inject.Singleton
import org.eclipse.microprofile.config.inject.ConfigProperty

/**
 * Se a aplicação também é worker (AD-34): trata os eventos da outbox e envia e-mails. No piloto, a API e o worker
 * são um processo só; com `JANDAIRA_WORKER=false`, a aplicação é só API, para os dois rodarem separados.
 */
@Singleton
class WorkerMode(@ConfigProperty(name = "jandaira.worker.enabled") val enabled: Boolean) {
    /** Para `@Scheduled(skipExecutionIf = ...)`: na API, as tarefas do worker nem começam. */
    @Singleton
    class Disabled(private val workerMode: WorkerMode) : Scheduled.SkipPredicate {
        override fun test(execution: ScheduledExecution) = !workerMode.enabled
    }
}

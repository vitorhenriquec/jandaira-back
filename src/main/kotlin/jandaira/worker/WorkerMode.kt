package jandaira.worker

import io.quarkus.scheduler.Scheduled
import io.quarkus.scheduler.ScheduledExecution
import jakarta.inject.Singleton
import org.eclipse.microprofile.config.inject.ConfigProperty

/**
 * A mesma imagem roda como API ou como worker (AD-34). Só o worker publica a outbox, consome o NATS e envia
 * e-mails; a API nunca abre conexão com o NATS.
 */
@Singleton
class WorkerMode(@ConfigProperty(name = "jandaira.worker.enabled") val enabled: Boolean) {
    /** Para `@Scheduled(skipExecutionIf = ...)`: na API, as tarefas do worker nem começam. */
    @Singleton
    class Disabled(private val workerMode: WorkerMode) : Scheduled.SkipPredicate {
        override fun test(execution: ScheduledExecution) = !workerMode.enabled
    }
}

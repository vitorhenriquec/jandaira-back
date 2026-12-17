package jandaira.worker

import io.quarkus.runtime.annotations.CommandLineArguments
import io.quarkus.scheduler.Scheduled
import io.quarkus.scheduler.ScheduledExecution
import jakarta.inject.Singleton
import org.eclipse.microprofile.config.inject.ConfigProperty

/**
 * Se a aplicação também é worker (AD-34): trata os eventos da outbox e envia e-mails. No piloto, a API e o worker
 * são um processo só; com `JANDAIRA_WORKER=false`, a aplicação é só API, para os dois rodarem separados.
 *
 * Com argumentos, a aplicação roda um comando no servidor e termina; ela nunca é worker, porque os eventos que
 * tomasse ficariam presos até o prazo de posse vencer, e o comando não deve enviar e-mails.
 */
@Singleton
class WorkerMode(
    @ConfigProperty(name = "jandaira.worker.enabled") configured: Boolean,
    @CommandLineArguments arguments: Array<String>,
) {
    val enabled = configured && arguments.isEmpty()

    /** Para `@Scheduled(skipExecutionIf = ...)`: na API, as tarefas do worker nem começam. */
    @Singleton
    class Disabled(private val workerMode: WorkerMode) : Scheduled.SkipPredicate {
        override fun test(execution: ScheduledExecution) = !workerMode.enabled
    }
}

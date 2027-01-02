package jandaira.worker

import io.quarkus.arc.All
import io.quarkus.scheduler.Scheduled
import jakarta.enterprise.context.ApplicationScoped
import org.jboss.logging.Logger
import java.time.Clock
import java.time.Instant

/** No worker, apaga o que venceu: ao ligar e, depois, a cada hora. */
@ApplicationScoped
class CleanupWorker(@All private val cleanups: MutableList<Cleanup>, private val clock: Clock) {
    private val log = Logger.getLogger(CleanupWorker::class.java)

    @Scheduled(
        every = "{jandaira.worker.cleanup-every}",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
        skipExecutionIf = WorkerMode.Disabled::class,
    )
    fun cleanExpired() {
        val now = clock.instant()
        cleanups.forEach { run(it, now) }
    }

    /** Uma limpeza que falha não segura as outras. Do erro, só o tipo: a mensagem pode trazer dado de alguém. */
    private fun run(cleanup: Cleanup, now: Instant) {
        try {
            val cleaned = cleanup.run(now)
            if (cleaned > 0) log.infof("Limpeza de %s: %d", cleanup.dataType, cleaned)
        } catch (error: Exception) {
            log.warnf("A limpeza de %s falhou (%s); nova tentativa na próxima rodada", cleanup.dataType, error.javaClass.name)
        }
    }
}

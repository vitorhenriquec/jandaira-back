package jandaira.events.application

import java.time.Clock
import java.time.Duration

private const val BATCH_SIZE = 10

// Mais que o tempo que o envio espera o servidor de e-mail (quarkus.mailer.timeout, 60 s).
private val LEASE = Duration.ofMinutes(2)

/** Um evento que falhou e volta daqui a [delay]. [errorType] é só o tipo do erro, que não traz dado de ninguém. */
data class Retry(val eventType: String, val errorType: String, val delay: Duration)

/** O que uma rodada fez: quantos eventos tomou e quais voltam mais tarde. */
data class Round(val claimed: Int, val retries: List<Retry>)

/** Trata os eventos vencidos da outbox, cada um com o tratador do seu tipo. Cada tipo tem um só. */
class HandlePendingEvents(
    private val pendingEvents: PendingEvents,
    handlers: List<EventHandler>,
    private val clock: Clock,
) {
    private val handlerByType = handlers.groupBy(EventHandler::type).mapValues { (type, sameType) ->
        sameType.singleOrNull() ?: error("O tipo $type tem ${sameType.size} tratadores; cada tipo tem um só")
    }

    /**
     * Trata os eventos vencidos, um de cada vez, fora de transação: o envio demora e não pode prender o banco.
     * Um evento que falha volta mais tarde, sem segurar os outros.
     */
    fun execute(): Round {
        val claimed = pendingEvents.claimDue(BATCH_SIZE, LEASE)
        return Round(claimed.size, claimed.mapNotNull(::handle))
    }

    private fun handle(claimed: ClaimedEvent): Retry? {
        val event = claimed.event
        return try {
            val handler = handlerByType[event.type] ?: error("Ninguém trata eventos do tipo ${event.type}")
            handler.handle(event)
            pendingEvents.markHandled(event.id, clock.instant())
            null
        } catch (error: Exception) {
            val delay = retryDelayAfter(claimed.attempt.toLong())
            pendingEvents.retryLater(event.id, delay)
            Retry(event.type, error.javaClass.name, delay)
        }
    }
}

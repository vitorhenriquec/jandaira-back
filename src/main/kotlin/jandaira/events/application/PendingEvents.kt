package jandaira.events.application

import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Eventos da outbox que ainda não foram tratados. */
interface PendingEvents {
    /**
     * Toma até [limit] eventos vencidos, dos mais velhos aos mais novos, e os segura por [lease]: até lá, nenhum
     * outro worker os vê. Se este worker cair no meio, eles voltam sozinhos quando o prazo passar.
     */
    fun claimDue(limit: Int, lease: Duration): List<ClaimedEvent>

    fun markHandled(id: UUID, at: Instant)

    /** Devolve o evento, para outra tentativa daqui a [delay]. */
    fun retryLater(id: UUID, delay: Duration)
}

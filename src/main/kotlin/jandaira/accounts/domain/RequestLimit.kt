package jandaira.accounts.domain

import java.time.Duration
import java.time.Instant

/**
 * Quantos pedidos cabem em uma janela que corre com o tempo. Quem chega ao máximo espera o mais antigo dos contados
 * sair da janela, e não uma janela inteira a partir do último, como em [AttemptLimit].
 */
class RequestLimit(val maximum: Int, private val window: Duration) {
    /** Recebe os últimos pedidos, do mais novo para o mais antigo. Devolve nulo se não há espera. */
    fun remainingWait(latestRequests: List<Instant>, now: Instant): Duration? {
        val oldestCounted = latestRequests.getOrNull(maximum - 1) ?: return null
        return Duration.between(now, oldestCounted.plus(window)).takeIf { it.isPositive }
    }
}

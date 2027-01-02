package jandaira.accounts.domain

import java.time.Duration
import java.time.Instant

/** Quantos erros cabem em uma janela de tempo. Quem chega ao máximo espera uma janela inteira, a partir do último. */
class AttemptLimit(val maximum: Int, private val window: Duration) {
    /**
     * Recebe os últimos erros, do mais novo para o mais antigo. Devolve nulo se não há espera.
     * Olhar só os erros "dos últimos 15 minutos" encurtaria a espera: os primeiros sairiam da conta no meio dela.
     */
    fun remainingWait(latestFailures: List<Instant>, now: Instant): Duration? {
        val oldest = latestFailures.getOrNull(maximum - 1) ?: return null
        val newest = latestFailures.first()
        if (Duration.between(oldest, newest) >= window) return null
        return Duration.between(now, newest.plus(window)).takeIf { it.isPositive }
    }
}

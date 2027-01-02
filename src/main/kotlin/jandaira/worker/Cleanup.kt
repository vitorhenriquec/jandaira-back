package jandaira.worker

import java.time.Instant

/**
 * Apaga um tipo de dado que venceu, no módulo dono dele. Rodar de novo, ou em dois workers ao mesmo tempo, dá o mesmo
 * resultado. Se falha, lança o erro, e a limpeza volta na rodada seguinte.
 */
interface Cleanup {
    /** O nome do dado no log, que não traz mais nada sobre ele. */
    val dataType: String

    /** Apaga o que já venceu em [now] e devolve quantas linhas mudaram. */
    fun run(now: Instant): Int
}

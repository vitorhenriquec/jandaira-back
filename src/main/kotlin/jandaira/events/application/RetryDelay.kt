package jandaira.events.application

import java.time.Duration

private val FIRST_WAIT = Duration.ofSeconds(1)
private val LONGEST_WAIT = Duration.ofMinutes(5)

// A partir daqui, a espera já passou do teto; o limite também evita estourar o deslocamento de bits.
private const val DELIVERIES_UNTIL_THE_CEILING = 10

/**
 * Quanto um consumidor espera antes de tentar de novo, depois da entrega número [delivery] (a primeira é 1):
 * 1 s, e o dobro a cada falha, até 5 minutos. Ele nunca desiste.
 */
fun retryDelayAfter(delivery: Long): Duration {
    val doublings = (delivery - 1).coerceIn(0, DELIVERIES_UNTIL_THE_CEILING.toLong())
    return minOf(FIRST_WAIT.multipliedBy(1L shl doublings.toInt()), LONGEST_WAIT)
}

package jandaira.accounts.adapters

import jakarta.enterprise.inject.Produces
import jakarta.inject.Singleton
import java.time.Clock

/**
 * Relógio das contagens de tentativas, da outbox e do prazo dos links.
 * Injetado, para os testes poderem adiantar a hora.
 */
class SystemClock {
    @Produces
    @Singleton
    fun clock(): Clock = Clock.systemUTC()
}

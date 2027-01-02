package jandaira.clock

import jakarta.enterprise.inject.Produces
import jakarta.inject.Singleton
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.time.Clock
import java.time.ZoneId

/**
 * Relógio das contagens de tentativas, da outbox e do prazo dos links.
 * Injetado, para os testes poderem adiantar a hora.
 */
class SystemClock {
    @Produces
    @Singleton
    fun clock(): Clock = Clock.systemUTC()

    /** O fuso do que a pessoa lê, como a data de uma mensagem. O relógio e o banco continuam em UTC. */
    @Produces
    @Singleton
    fun zone(@ConfigProperty(name = "jandaira.zone") zone: ZoneId): ZoneId = zone
}

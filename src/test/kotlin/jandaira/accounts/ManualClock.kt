package jandaira.accounts

import io.quarkus.test.Mock
import jakarta.inject.Singleton
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Relógio que só anda quando o teste manda, e nunca para trás. Nos testes da API, fica no lugar do relógio do
 * sistema e vale para todos: cada teste usa a própria rede, então adiantá-lo não muda o resultado dos outros.
 */
@Mock
@Singleton
class ManualClock : Clock() {
    @Volatile
    private var now = Instant.parse("2026-12-14T12:00:00Z")

    fun advance(duration: Duration) {
        now += duration
    }

    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = error("Nenhum teste usa outro fuso")
}

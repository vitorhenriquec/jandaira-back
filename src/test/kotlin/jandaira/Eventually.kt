package jandaira

import java.time.Duration
import java.time.Instant

/** Espera o worker: repete [probe] até ele devolver algo, ou falha dizendo [what] não aconteceu. */
fun <T : Any> eventually(what: String, timeout: Duration = Duration.ofSeconds(60), probe: () -> T?): T {
    val deadline = Instant.now() + timeout
    while (Instant.now() < deadline) {
        probe()?.let { return it }
        Thread.sleep(200)
    }
    throw AssertionError("Depois de ${timeout.seconds} s, ainda não: $what")
}

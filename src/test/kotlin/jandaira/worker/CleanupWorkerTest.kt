package jandaira.worker

import jandaira.accounts.ManualClock
import jandaira.logWhile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class CleanupWorkerTest {
    private val clock = ManualClock()
    private val first = FakeCleanup("primeiros", cleaned = 3)
    private val second = FakeCleanup("segundos", cleaned = 0)
    private val worker = CleanupWorker(mutableListOf(first, second), clock)

    @Test
    fun `AD-34 runs every cleanup with the time of the clock`() {
        val start = clock.instant()
        worker.cleanExpired()
        clock.advance(Duration.ofHours(1))
        worker.cleanExpired()

        listOf(first, second).forEach { assertEquals(listOf(start, start + Duration.ofHours(1)), it.runs) }
    }

    @Test
    fun `AD-34 one failure does not stop the others, and is tried again in the next round`() {
        first.failure = IllegalStateException("ana@exemplo.com")
        worker.cleanExpired()
        assertEquals(1, second.runs.size)

        first.failure = null
        worker.cleanExpired()

        assertEquals(2, first.runs.size)
    }

    @Test
    fun `AD-27 the log tells only the type of the data, how many and the type of the error`() {
        val log = logWhile {
            worker.cleanExpired()
            first.failure = IllegalStateException("ana@exemplo.com")
            worker.cleanExpired()
        }

        assertTrue(log.contains("Limpeza de primeiros: 3 "), log)
        assertTrue(log.contains("A limpeza de primeiros falhou (java.lang.IllegalStateException)"), log)
        listOf("ana@exemplo.com", "segundos").forEach { assertFalse(log.contains(it), log) }
    }
}

private class FakeCleanup(override val dataType: String, private val cleaned: Int) : Cleanup {
    val runs = mutableListOf<Instant>()
    var failure: Exception? = null

    override fun run(now: Instant): Int {
        runs += now
        failure?.let { throw it }
        return cleaned
    }
}

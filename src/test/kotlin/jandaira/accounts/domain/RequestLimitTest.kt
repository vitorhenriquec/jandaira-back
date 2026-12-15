package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private val START = Instant.parse("2026-12-15T12:00:00Z")
private val FIVE_AN_HOUR = RequestLimit(maximum = 5, window = Duration.ofHours(1))

class RequestLimitTest {
    /** Pedidos nos minutos dados, do mais novo para o mais antigo, como a contagem os entrega. */
    private fun requestsAt(vararg minutes: Long) = minutes.map { START.plus(Duration.ofMinutes(it)) }.sortedDescending()

    private fun minute(minute: Long) = START.plus(Duration.ofMinutes(minute))

    @Test
    fun `a sixth request waits until the oldest of the five leaves the hour`() {
        assertEquals(Duration.ofMinutes(55), FIVE_AN_HOUR.remainingWait(requestsAt(0, 1, 2, 3, 4), minute(5)))
    }

    @Test
    fun `at exactly the end of the window there is no wait`() {
        assertNull(FIVE_AN_HOUR.remainingWait(requestsAt(0, 1, 2, 3, 4), minute(60)))
        val justBefore = minute(60).minusSeconds(1)
        assertEquals(Duration.ofSeconds(1), FIVE_AN_HOUR.remainingWait(requestsAt(0, 1, 2, 3, 4), justBefore))
    }

    @Test
    fun `fewer requests than the maximum, or older than the window, do not wait`() {
        assertNull(FIVE_AN_HOUR.remainingWait(requestsAt(0, 1, 2, 3), minute(5)))
        assertNull(FIVE_AN_HOUR.remainingWait(emptyList(), minute(5)))
        assertNull(FIVE_AN_HOUR.remainingWait(requestsAt(0, 61, 62, 63, 64), minute(65)))
    }

    @Test
    fun `only the newest requests up to the maximum count`() {
        // O pedido do minuto 0 já não está entre os cinco contados; o mais antigo deles é o do minuto 1.
        assertEquals(Duration.ofMinutes(55), FIVE_AN_HOUR.remainingWait(requestsAt(0, 1, 2, 3, 4, 5), minute(6)))
    }

    @Test
    fun `one a minute waits what is left of the minute`() {
        val oneAMinute = RequestLimit(maximum = 1, window = Duration.ofMinutes(1))
        assertEquals(Duration.ofSeconds(40), oneAMinute.remainingWait(listOf(START), START.plusSeconds(20)))
    }
}

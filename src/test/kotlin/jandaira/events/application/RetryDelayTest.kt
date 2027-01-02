package jandaira.events.application

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

class RetryDelayTest {
    @Test
    fun `starts at 1 second and doubles after each failed delivery`() {
        assertEquals(
            listOf(1L, 2L, 4L, 8L, 16L, 32L, 64L, 128L, 256L),
            (1L..9L).map { retryDelayAfter(it).seconds },
        )
    }

    @Test
    fun `stops growing at 5 minutes and never gives up`() {
        listOf(10L, 11L, 64L, 1_000_000L, Long.MAX_VALUE).forEach {
            assertEquals(Duration.ofMinutes(5), retryDelayAfter(it), "entrega $it")
        }
    }
}

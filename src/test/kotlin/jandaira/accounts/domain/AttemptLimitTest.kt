package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class AttemptLimitTest {
    private val limit = AttemptLimit(maximum = 5, window = Duration.ofMinutes(15))
    private val start = Instant.parse("2026-12-14T12:00:00Z")

    @Test
    fun `there is no wait before the fifth failure`() {
        assertNull(limit.remainingWait(emptyList(), start))
        assertNull(limit.remainingWait(failuresAtMinutes(0, 0, 0, 0), start))
    }

    @Test
    fun `the wait lasts 15 minutes from the fifth failure, not from the first`() {
        val failures = failuresAtMinutes(0, 2, 4, 6, 10)

        assertEquals(Duration.ofMinutes(15), limit.remainingWait(failures, atMinute(10)))
        assertEquals(Duration.ofMinutes(1), limit.remainingWait(failures, atMinute(24)))
        assertEquals(Duration.ofNanos(1), limit.remainingWait(failures, atMinute(25).minusNanos(1)))
        assertNull(limit.remainingWait(failures, atMinute(25)))
    }

    @Test
    fun `five failures spread over 15 minutes or more do not block`() {
        assertNull(limit.remainingWait(failuresAtMinutes(0, 1, 2, 3, 15), atMinute(15)))
        assertEquals(
            Duration.ofMinutes(15),
            limit.remainingWait(failuresAtMinutes(0, 1, 2, 3, 14), atMinute(14)),
        )
    }

    @Test
    fun `only the latest failures matter`() {
        assertNull(limit.remainingWait(failuresAtMinutes(0, 0, 0, 0, 0, 16), atMinute(16)))
    }

    private fun atMinute(minute: Long) = start.plus(Duration.ofMinutes(minute))

    /** Do mais novo para o mais antigo, como o banco devolve. */
    private fun failuresAtMinutes(vararg minutes: Long) = minutes.map(::atMinute).reversed()
}

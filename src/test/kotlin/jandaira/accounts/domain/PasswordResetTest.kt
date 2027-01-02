package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

private val REQUESTED = Instant.parse("2026-12-17T12:00:00Z")
private val SENT = REQUESTED + Duration.ofMinutes(2)
private val ONE_SECOND = Duration.ofSeconds(1)
private val FIFTEEN_MINUTES = Duration.ofMinutes(15)

class PasswordResetTest {
    private val account = AccountId(UUID.randomUUID())

    @Test
    fun `the code ignores spaces and dashes between the numbers`() {
        listOf("482913", "482-913", " 482 913 ", "482\u00A0913").forEach { assertEquals("482913", ResetCode.of(it).value) }
    }

    @Test
    fun `secrets never show in the log`() {
        listOf(ResetCode("482913"), ResetCodeHash(byteArrayOf(1)), ResetPermission("482913"), ResetPermissionHash(byteArrayOf(1)))
            .forEach { assertTrue(it.toString().endsWith("(***)"), it.toString()) }
    }

    @Test
    fun `the worker gives up 15 minutes after the request`() {
        val reset = PasswordReset(UUID.randomUUID(), account, REQUESTED)

        assertFalse(reset.isTooLateToSend(REQUESTED + FIFTEEN_MINUTES - ONE_SECOND))
        assertTrue(reset.isTooLateToSend(REQUESTED + FIFTEEN_MINUTES))
    }

    @Test
    fun `a request sent, discarded or replaced sends nothing again`() {
        assertFalse(PasswordReset(UUID.randomUUID(), account, REQUESTED).isSettled)
        assertTrue(sent().isSettled)
        assertTrue(PasswordReset(UUID.randomUUID(), null, REQUESTED, discardedAt = REQUESTED).isSettled)
        assertTrue(PasswordReset(UUID.randomUUID(), account, REQUESTED, replacedAt = REQUESTED).isSettled)
    }

    @Test
    fun `the code is valid for 15 minutes from the sending, not from the request`() {
        assertTrue(sent().acceptsCode(SENT + FIFTEEN_MINUTES - ONE_SECOND))
        assertFalse(sent().acceptsCode(SENT + FIFTEEN_MINUTES))
    }

    @Test
    fun `a code never sent, replaced or used is not valid`() {
        assertFalse(PasswordReset(UUID.randomUUID(), account, REQUESTED).acceptsCode(SENT))
        assertFalse(sent(replacedAt = SENT).acceptsCode(SENT))
        assertFalse(sent(usedAt = SENT).acceptsCode(SENT))
    }

    @Test
    fun `a code with 6 characters is complete, spaces and dashes aside`() {
        listOf("482913", "482 913", "abcdef").forEach { assertTrue(ResetCode.of(it).isComplete, it) }
        listOf("", "   ", "4829", "4829-1", "4829131").forEach { assertFalse(ResetCode.of(it).isComplete, it) }
    }

    @Test
    fun `the code accepts 4 errors, and the fifth ends it`() {
        assertEquals(5, sent().remainingAttempts)
        assertEquals(1, sent(failedAttempts = 4).remainingAttempts)
        assertTrue(sent(failedAttempts = 4).acceptsCode(SENT))
        assertFalse(sent(failedAttempts = 5).acceptsCode(SENT))
    }

    @Test
    fun `5 errors after the right code do not take the permission back`() {
        assertTrue(sent(permissionExpiresAt = SENT + FIFTEEN_MINUTES, failedAttempts = 5).permitsChange(SENT))
    }

    @Test
    fun `the permission is valid until its deadline, once, while the request is not replaced`() {
        val deadline = SENT + FIFTEEN_MINUTES

        assertTrue(sent(permissionExpiresAt = deadline).permitsChange(deadline - ONE_SECOND))
        assertFalse(sent(permissionExpiresAt = deadline).permitsChange(deadline))
        assertFalse(sent().permitsChange(SENT))
        assertFalse(sent(permissionExpiresAt = deadline, usedAt = SENT).permitsChange(SENT))
        assertFalse(sent(permissionExpiresAt = deadline, replacedAt = SENT).permitsChange(SENT))
    }

    private fun sent(
        replacedAt: Instant? = null,
        usedAt: Instant? = null,
        permissionExpiresAt: Instant? = null,
        failedAttempts: Int = 0,
    ) = PasswordReset(
        UUID.randomUUID(), account, REQUESTED, sentAt = SENT, replacedAt = replacedAt, usedAt = usedAt,
        permissionExpiresAt = permissionExpiresAt, failedAttempts = failedAttempts,
    )
}

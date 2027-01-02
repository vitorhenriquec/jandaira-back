package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Duration
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"

class SendPasswordResetCodeTest {
    private val accounts = InMemoryAccounts()
    private val requests = InMemoryPasswordResetRequests()
    private val mailer = RecordingPasswordResetMailer()
    private val clock = ManualClock()
    private val sendPasswordResetCode = SendPasswordResetCode(requests, accounts, NumberedResetCodes(), mailer, clock)

    private val ana = checkNotNull(
        accounts.add((PersonName.check("Ana") as Accepted).value, (Email.check(EMAIL) as Accepted).value, PasswordHash("x")),
    )

    @Test
    fun `draws the code when sending and keeps only its HMAC, bound to the e-mail`() {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        clock.advance(Duration.ofMinutes(3))

        sendPasswordResetCode.execute(request)

        assertEquals(listOf(EMAIL to "000001"), mailer.sent.map { it.email to it.code })
        val row = requests.row(request)
        assertEquals("$EMAIL:000001".reversed(), row.codeHash)
        assertEquals(clock.instant(), row.sentAt, "o prazo do código conta do envio")
    }

    @Test
    fun `the same request delivered again sends no other message`() {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())

        sendPasswordResetCode.execute(request)
        sendPasswordResetCode.execute(request)

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `a request without an account is discarded without any message`() {
        val request = requests.add("bia@exemplo.com", SCHOOL_NETWORK, null, clock.instant())

        sendPasswordResetCode.execute(request)

        assertTrue(mailer.sent.isEmpty())
        assertEquals(clock.instant(), requests.row(request).discardedAt)
        assertNull(requests.row(request).codeHash)
    }

    @Test
    fun `an account deleted after the request gets nothing`() {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, AccountId(UUID.randomUUID()), clock.instant())

        sendPasswordResetCode.execute(request)

        assertTrue(mailer.sent.isEmpty())
        assertNotNull(requests.row(request).discardedAt)
    }

    @Test
    fun `a worker that comes back 15 minutes or more after the request discards it without sending`() {
        val late = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        clock.advance(Duration.ofMinutes(15))

        sendPasswordResetCode.execute(late)

        assertTrue(mailer.sent.isEmpty())
        assertEquals(clock.instant(), requests.row(late).discardedAt)
    }

    @Test
    fun `a request still sends 1 second before the 15 minutes`() {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        clock.advance(Duration.ofMinutes(15).minusSeconds(1))

        sendPasswordResetCode.execute(request)

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `a failed sending marks nothing as sent, and the next attempt sends another code`() {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }

        assertThrows(IOException::class.java) { sendPasswordResetCode.execute(request) }
        assertNull(requests.row(request).sentAt)

        mailer.beforeSending = {}
        sendPasswordResetCode.execute(request)
        assertEquals(listOf("000002"), mailer.sent.map { it.code })
        assertEquals("$EMAIL:000002".reversed(), requests.row(request).codeHash)
    }

    @Test
    fun `only the last code sent is valid, and an older request does not send after it`() {
        val older = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        val newer = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())

        sendPasswordResetCode.execute(newer)
        sendPasswordResetCode.execute(older)

        assertEquals(1, mailer.sent.size)
        assertEquals(clock.instant(), requests.row(older).replacedAt)
        assertNull(requests.row(newer).replacedAt)
    }

    @Test
    fun `a newer code sent replaces the one already sent`() {
        val first = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        sendPasswordResetCode.execute(first)
        val second = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())

        sendPasswordResetCode.execute(second)

        assertNotNull(requests.row(first).replacedAt)
        assertNull(requests.row(second).replacedAt)
        assertEquals(2, mailer.sent.size)
    }
}

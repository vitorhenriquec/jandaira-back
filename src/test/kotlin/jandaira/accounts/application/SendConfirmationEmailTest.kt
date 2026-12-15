package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Accepted
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Duration
import java.util.UUID

class SendConfirmationEmailTest {
    private val accounts = InMemoryAccounts()
    private val confirmations = InMemoryEmailConfirmations()
    private val tokens = NumberedConfirmationTokens()
    private val mailer = RecordingConfirmationMailer()
    private val clock = ManualClock()
    private val sendConfirmationEmail = SendConfirmationEmail(accounts, confirmations, tokens, mailer, clock)

    private val ana = add("Ana Souza", "ana@exemplo.com")

    @Test
    fun `sends the message with a new link to the e-mail of the account`() {
        sendConfirmationEmail.execute(requestAt(1), ana)

        val message = mailer.sent.single()
        assertEquals("ana@exemplo.com", message.email)
        assertEquals("Ana Souza", message.name)
        assertEquals("link-1", message.token)
        assertEquals("1-knil", confirmations.byAccount.getValue(ana).tokenHash, "o banco guarda só o resumo")
    }

    @Test
    fun `the link lasts 7 days counted from the sending, not from the request`() {
        val requestedAt = clock.instant()
        mailer.beforeSending = { clock.advance(Duration.ofDays(2)) }

        sendConfirmationEmail.execute(requestAt(1), ana)

        val confirmation = confirmations.byAccount.getValue(ana)
        assertEquals(requestedAt + Duration.ofDays(2), confirmation.sentAt)
        assertEquals(requestedAt + Duration.ofDays(9), confirmation.expiresAt)
    }

    @Test
    fun `the same request delivered again sends no other message`() {
        sendConfirmationEmail.execute(requestAt(1), ana)
        sendConfirmationEmail.execute(requestAt(1), ana)

        assertEquals(1, mailer.sent.size)
        assertEquals("1-knil", confirmations.byAccount.getValue(ana).tokenHash, "o link enviado continua valendo")
    }

    @Test
    fun `a request older than the one already sent arrives late and sends nothing`() {
        sendConfirmationEmail.execute(requestAt(2), ana)
        sendConfirmationEmail.execute(requestAt(1), ana)

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `a request older than one prepared but not yet sent sends nothing and does not take its place`() {
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }
        assertThrows(IOException::class.java) { sendConfirmationEmail.execute(requestAt(2), ana) }
        mailer.beforeSending = {}

        sendConfirmationEmail.execute(requestAt(1), ana)

        assertTrue(mailer.sent.isEmpty())
        assertEquals(requestAt(2), confirmations.byAccount.getValue(ana).request)
    }

    @Test
    fun `a newer request sends a new link that replaces the previous one`() {
        sendConfirmationEmail.execute(requestAt(1), ana)
        sendConfirmationEmail.execute(requestAt(2), ana)

        assertEquals(listOf("link-1", "link-2"), mailer.sent.map { it.token })
        assertEquals("2-knil", confirmations.byAccount.getValue(ana).tokenHash)
    }

    @Test
    fun `a failed sending marks nothing as sent, and the next attempt sends one message`() {
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }

        assertThrows(IOException::class.java) { sendConfirmationEmail.execute(requestAt(1), ana) }
        assertNull(confirmations.byAccount.getValue(ana).sentAt)
        assertTrue(mailer.sent.isEmpty())

        mailer.beforeSending = {}
        sendConfirmationEmail.execute(requestAt(1), ana)
        sendConfirmationEmail.execute(requestAt(1), ana)
        assertEquals(listOf("link-2"), mailer.sent.map { it.token })
        assertEquals("2-knil", confirmations.byAccount.getValue(ana).tokenHash)
    }

    @Test
    fun `an account that no longer exists gets nothing`() {
        sendConfirmationEmail.execute(requestAt(1), AccountId(UUID.randomUUID()))

        assertTrue(mailer.sent.isEmpty())
        assertTrue(confirmations.byAccount.isEmpty())
    }

    private fun add(name: String, email: String): AccountId {
        val personName = (PersonName.check(name) as Accepted).value
        val address = (Email.check(email) as Accepted).value
        return checkNotNull(accounts.add(personName, address, PasswordHash("x")))
    }
}

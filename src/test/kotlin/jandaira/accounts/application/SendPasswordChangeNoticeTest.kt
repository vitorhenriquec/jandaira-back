package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"

class SendPasswordChangeNoticeTest {
    private val accounts = InMemoryAccounts()
    private val requests = InMemoryPasswordResetRequests()
    private val mailer = RecordingPasswordChangeMailer()
    private val clock = ManualClock()
    private val sendPasswordChangeNotice = SendPasswordChangeNotice(requests, accounts, mailer, clock)

    private val ana = checkNotNull(
        accounts.add((PersonName.check("Ana") as Accepted).value, (Email.check(EMAIL) as Accepted).value, PasswordHash("x")),
    )

    @Test
    fun `E01-REQ-44 a late notice still goes out, with the moment of the change and not of the sending`() {
        val changedAt = clock.instant()
        val request = usedRequest()
        clock.advance(Duration.ofDays(3))

        sendPasswordChangeNotice.execute(request)

        assertEquals(listOf(EMAIL to changedAt), mailer.sent)
        assertEquals(clock.instant(), requests.row(request).changeNoticeSentAt)
    }

    @Test
    fun `AD-34 the same change delivered again sends no other message`() {
        val request = usedRequest()

        repeat(2) { sendPasswordChangeNotice.execute(request) }

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `E01-REQ-44 two changes send two messages, each one with its own moment`() {
        val moments = List(2) {
            clock.advance(Duration.ofMinutes(5))
            clock.instant() to usedRequest()
        }

        moments.forEach { (_, request) -> sendPasswordChangeNotice.execute(request) }

        assertEquals(moments.map { (changedAt, _) -> EMAIL to changedAt }, mailer.sent)
    }

    @Test
    fun `AD-34 a failed sending marks nothing, and the next attempt sends`() {
        val request = usedRequest()
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }
        assertThrows(IOException::class.java) { sendPasswordChangeNotice.execute(request) }
        assertNull(requests.row(request).changeNoticeSentAt)

        mailer.beforeSending = {}
        sendPasswordChangeNotice.execute(request)

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `an unknown request, one that changed no password, or an account that no longer exists sends nothing`() {
        val notUsed = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        val withoutAccount = usedRequest(null)
        val deleted = usedRequest(AccountId(UUID.randomUUID()))

        listOf(UUID.randomUUID(), notUsed, withoutAccount, deleted).forEach(sendPasswordChangeNotice::execute)

        assertTrue(mailer.sent.isEmpty())
        assertTrue(requests.rows.all { it.changeNoticeSentAt == null })
    }

    /** Um pedido cujo código trocou a senha agora. */
    private fun usedRequest(account: AccountId? = ana): UUID =
        requests.add(EMAIL, SCHOOL_NETWORK, account, clock.instant()).also { requests.row(it).usedAt = clock.instant() }
}

/** Guarda o endereço e a hora das mensagens aceitas. [beforeSending] simula um envio que falha. */
private class RecordingPasswordChangeMailer : PasswordChangeMailer {
    val sent = mutableListOf<Pair<String, Instant>>()
    var beforeSending: () -> Unit = {}

    override fun sendPasswordChanged(recipient: AccountContact, changedAt: Instant) {
        beforeSending()
        sent += recipient.email to changedAt
    }
}

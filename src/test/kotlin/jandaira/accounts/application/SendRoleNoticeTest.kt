package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import java.util.UUID

class SendRoleNoticeTest {
    private val screen = RoleScreenFixture()
    private val notices = InMemoryRoleNotices()
    private val mailer = RecordingRoleNoticeMailer()
    private val sendRoleNotice = SendRoleNotice(screen.roleHistory, notices, screen.accounts, mailer, screen.clock)
    private val ana = screen.account("ana@exemplo.com")

    @Test
    fun `E01-REQ-39 tells the person once, also when the same change is delivered again`() {
        val given = record(null, Role.REVIEWER)

        repeat(2) { sendRoleNotice.execute(given) }

        assertEquals(listOf("ana@exemplo.com"), mailer.sent)
        assertEquals(mapOf(given to screen.clock.instant()), notices.sentAt)
    }

    @Test
    fun `a change that is not the last one is discarded, and the last one is told`() {
        val first = record(null, Role.REVIEWER)
        val taken = record(Role.REVIEWER, null)

        listOf(first, taken).forEach(sendRoleNotice::execute)
        assertTrue(mailer.sent.isEmpty())

        val again = record(null, Role.REVIEWER)
        listOf(first, again).forEach(sendRoleNotice::execute)
        assertEquals(1, mailer.sent.size)
        assertEquals(setOf(again), notices.sentAt.keys)
    }

    @Test
    fun `E01-REQ-39 tells which role was given, and nothing to who only loses one`() {
        sendRoleNotice.execute(record(null, Role.ADMINISTRATOR))
        sendRoleNotice.execute(record(Role.ADMINISTRATOR, Role.REVIEWER))
        sendRoleNotice.execute(record(Role.REVIEWER, null))

        assertEquals(listOf(Role.ADMINISTRATOR, Role.REVIEWER), mailer.roles)
    }

    @Test
    fun `a failed sending marks nothing, and the next attempt sends`() {
        val given = record(null, Role.REVIEWER)
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }
        assertThrows(IOException::class.java) { sendRoleNotice.execute(given) }
        assertTrue(notices.sentAt.isEmpty())

        mailer.beforeSending = {}
        sendRoleNotice.execute(given)

        assertEquals(1, mailer.sent.size)
    }

    @Test
    fun `an unknown change, or an account that no longer exists, sends nothing`() {
        val deleted = record(null, Role.REVIEWER, AccountId(UUID.randomUUID()))

        listOf(UUID.randomUUID(), deleted).forEach(sendRoleNotice::execute)

        assertTrue(mailer.sent.isEmpty())
    }

    private fun record(before: Role?, after: Role?, account: AccountId = ana): UUID {
        val author = RoleChangeAuthor.Person(screen.vitor)
        return screen.roleHistory.add(RoleChange(account, before, after, screen.clock.instant(), author))
    }
}

private class InMemoryRoleNotices : RoleNotices {
    val sentAt = mutableMapOf<UUID, Instant>()

    override fun wasSent(change: UUID) = change in sentAt

    override fun markSent(change: UUID, sentAt: Instant) {
        this.sentAt.putIfAbsent(change, sentAt)
    }
}

/** Guarda os endereços das mensagens aceitas. [beforeSending] simula um envio que falha. */
private class RecordingRoleNoticeMailer : RoleNoticeMailer {
    val sent = mutableListOf<String>()
    val roles = mutableListOf<Role>()
    var beforeSending: () -> Unit = {}

    override fun sendRoleGranted(recipient: AccountContact, role: Role) {
        beforeSending()
        sent += recipient.email
        roles += role
    }
}

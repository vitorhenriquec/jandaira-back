package jandaira.accounts.application

import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.AlreadyChanged
import jandaira.accounts.application.AccountRoleResult.EmailNotConfirmed
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.application.AccountRoleResult.UnknownValue
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Role.ADMINISTRATOR
import jandaira.accounts.domain.Role.REVIEWER
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.WrittenValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class ChangeReviewerRoleTest {
    private val screen = RoleScreenFixture()
    private val ana = screen.account("ana@exemplo.com")

    @Test
    fun `gives the role, writes who, when, before and after, and records the event`() {
        screen.clock.advance(Duration.ofMinutes(3))

        val result = screen.change(ana, REVIEWER, null) as Found

        assertEquals(REVIEWER, screen.accounts.roles[ana])
        val recorded = screen.roleHistory.recorded.single()
        val change = recorded.change
        assertEquals(listOf(ana, null, REVIEWER), listOf(change.account, change.before, change.after))
        assertEquals(screen.clock.instant(), change.changedAt)
        assertEquals(RoleChangeAuthor.Person(screen.vitor), change.author)
        assertEquals(listOf(recorded.id to screen.vitor), screen.events.rolesGranted)
        assertEquals(REVIEWER to recorded.id, result.account.role to result.account.lastRoleChange)
    }

    @Test
    fun `takes the role with another line in the history, and without an event`() {
        val given = lastChangeOf(screen.change(ana, REVIEWER, null))

        val result = screen.change(ana, null, given) as Found

        assertEquals(null, screen.accounts.roles[ana])
        assertEquals(listOf(null to REVIEWER, REVIEWER to null), steps())
        assertEquals(1, screen.events.rolesGranted.size)
        assertEquals(null to screen.roleHistory.recorded.last().id, result.account.role to result.account.lastRoleChange)
    }

    @Test
    fun `a role that changed before is refused, even if it is again the one the screen saw`() {
        val given = lastChangeOf(screen.change(ana, REVIEWER, null))
        screen.change(ana, null, given)

        listOf(null, given, UUID.randomUUID()).forEach {
            assertNothingChanges { assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, it, by = another)) }
        }
    }

    @Test
    fun `the same request again gives the same answer, with one change only`() {
        val first = lastChangeOf(screen.change(ana, REVIEWER, null))

        assertNothingChanges {
            val again = screen.change(ana, REVIEWER, null) as Found
            assertEquals(REVIEWER to first, again.account.role to again.account.lastRoleChange)
        }
    }

    @Test
    fun `the same request from another administrator is refused`() {
        screen.change(ana, REVIEWER, null)

        assertNothingChanges { assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, null, by = another)) }
    }

    @Test
    fun `a request that comes back after the change was undone is refused`() {
        val given = lastChangeOf(screen.change(ana, REVIEWER, null))
        screen.change(ana, null, given)

        assertNothingChanges { assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, null)) }
    }

    @Test
    fun `the role the account already has changes nothing`() {
        assertNothingChanges { assertEquals(null, (screen.change(ana, null, null) as Found).account.role) }
        val given = lastChangeOf(screen.change(ana, REVIEWER, null))
        assertNothingChanges {
            assertEquals(given, (screen.change(ana, REVIEWER, given) as Found).account.lastRoleChange)
        }
    }

    @Test
    fun `E01-REQ-27 an account without the e-mail confirmed cannot have the role`() {
        val davi = screen.account("davi@exemplo.com", isConfirmed = false)

        assertNothingChanges {
            assertEquals(EmailNotConfirmed, screen.change(davi, REVIEWER, null))
            assertTrue(screen.change(davi, null, null) is Found)
        }
    }

    @Test
    fun `the role of administrator is neither given nor taken`() {
        val rita = screen.account("rita@exemplo.com", role = ADMINISTRATOR)

        assertNothingChanges {
            assertEquals(UnknownValue, send(ana, WrittenValue("ADMINISTRATOR"), WrittenValue(null)))
            listOf(null, REVIEWER).forEach { assertEquals(AccountNotFound, screen.change(rita, it, null)) }
            assertEquals(AlreadyChanged, screen.change(rita, null, UUID.randomUUID()))
        }
    }

    @Test
    fun `a missing or unreadable field, and an unknown account, change nothing`() {
        assertNothingChanges {
            assertEquals(UnknownValue, send(ana, null, WrittenValue(null)))
            assertEquals(UnknownValue, send(ana, WrittenValue("REVIEWER"), null))
            assertEquals(UnknownValue, send(ana, WrittenValue("REVIEWER"), WrittenValue("abc")))
            assertEquals(AccountNotFound, screen.change(AccountId(UUID.randomUUID()), REVIEWER, null))
            val unreadable = RequestedRoleText("abc", WrittenValue("REVIEWER"), WrittenValue(null))
            assertEquals(AccountNotFound, screen.send(unreadable))
        }
    }

    @Test
    fun `refuses who cannot change it before looking at the request`() {
        val good = RequestedRoleText("${ana.value}", WrittenValue("REVIEWER"), WrittenValue(null))
        val unreadable = RequestedRoleText("abc", null, null)

        assertNothingChanges {
            listOf(good, unreadable).forEach { text ->
                assertEquals(NoSession, screen.send(text, token = null))
                assertEquals(NoSession, screen.send(text, token = SessionToken("outra")))
                listOf(null, REVIEWER).forEach { assertEquals(NotAdministrator, screen.send(text, role = it)) }
                assertEquals(NotAdministrator, screen.send(text, by = ana, role = REVIEWER))
            }
        }
    }

    @Test
    fun `a change that ends while this one waits for the account is the one that counts`() {
        screen.accounts.beforeLocking = {
            screen.accounts.beforeLocking = {}
            screen.change(ana, REVIEWER, null, by = another)
        }

        assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, null))

        assertEquals(1, screen.roleHistory.changes.size)
    }

    private val another = AccountId(UUID.randomUUID())

    private fun send(account: AccountId, role: WrittenValue?, lastChange: WrittenValue?) =
        screen.send(RequestedRoleText("${account.value}", role, lastChange))

    private fun lastChangeOf(result: AccountRoleResult) = checkNotNull((result as Found).account.lastRoleChange)

    private fun steps() = screen.roleHistory.changes.map { change: RoleChange -> change.before to change.after }

    private fun assertNothingChanges(action: () -> Unit) {
        val before = state()
        action()
        assertEquals(before, state())
    }

    private fun state(): List<Any> =
        listOf(screen.accounts.roles.toMap<AccountId, Role>(), steps(), screen.events.rolesGranted.toList())
}

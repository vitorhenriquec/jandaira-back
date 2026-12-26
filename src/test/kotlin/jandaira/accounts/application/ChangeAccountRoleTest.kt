package jandaira.accounts.application

import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.AlreadyChanged
import jandaira.accounts.application.AccountRoleResult.EmailNotConfirmed
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.LastAdministrator
import jandaira.accounts.application.AccountRoleResult.MustWait
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.application.AccountRoleResult.PasswordMissing
import jandaira.accounts.application.AccountRoleResult.PasswordWrong
import jandaira.accounts.application.AccountRoleResult.UnknownValue
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Role.ADMINISTRATOR
import jandaira.accounts.domain.Role.REVIEWER
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.WrittenValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val VITOR = "vitor@exemplo.com"

class ChangeAccountRoleTest {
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
    fun `E01-REQ-35 with the right password, each change with the role of administrator swaps one role for another`() {
        var last: UUID? = null
        listOf(ADMINISTRATOR, REVIEWER, ADMINISTRATOR, null).forEach { role ->
            val result = screen.change(ana, role, last, password = RIGHT_PASSWORD) as Found
            last = checkNotNull(result.account.lastRoleChange)
            assertEquals(role to role, result.account.role to screen.accounts.roles[ana])
        }

        val expected = listOf(
            null to ADMINISTRATOR, ADMINISTRATOR to REVIEWER, REVIEWER to ADMINISTRATOR, ADMINISTRATOR to null,
        )
        assertEquals(expected, steps())
        assertEquals(3, screen.events.rolesGranted.size)
    }

    @Test
    fun `without the password, nothing changes and no failure counts, also during the wait`() {
        val rita = screen.account("rita@exemplo.com", role = ADMINISTRATOR)
        val askWithoutPassword = {
            listOf(null, "").forEach {
                assertEquals(PasswordMissing, screen.change(ana, ADMINISTRATOR, null, password = it))
                listOf(null, REVIEWER).forEach { role ->
                    assertEquals(PasswordMissing, screen.change(rita, role, null, password = it))
                }
            }
        }

        assertNothingChanges(askWithoutPassword)
        assertEquals(0, screen.failedSignIns.size)
        failFiveTimes()
        assertNothingChanges(askWithoutPassword)
        assertEquals(5, screen.failedSignIns.size)
    }

    @Test
    fun `five wrong passwords count, and then even the right one must wait, without being calculated`() {
        assertNothingChanges {
            failFiveTimes()
            val calculated = screen.passwordHasher.count
            val refused = screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD) as MustWait
            assertEquals(Duration.ofMinutes(15), refused.remaining)
            assertEquals(calculated, screen.passwordHasher.count)
        }
        assertEquals(5, screen.failedSignIns.size)
    }

    @Test
    fun `the right password forgets the failures, even when the change is refused`() {
        val davi = screen.account("davi@exemplo.com", isConfirmed = false)
        repeat(4) { assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = WRONG_PASSWORD)) }

        assertNothingChanges {
            assertEquals(EmailNotConfirmed, screen.change(davi, ADMINISTRATOR, null, password = RIGHT_PASSWORD))
        }

        assertEquals(0, screen.failedSignIns.latestOf("vitor@exemplo.com", screen.network, 5).size)
    }

    @Test
    fun `AD-27 the password typed here counts for the account, and the right one starts the count again`() {
        screen.accounts.failedPasswordChecks[VITOR] = 98
        assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = WRONG_PASSWORD))
        assertEquals(99, screen.accounts.failedPasswordChecks[VITOR])

        assertTrue(screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD) is Found)

        assertEquals(null, screen.accounts.failedPasswordChecks[VITOR])
    }

    @Test
    fun `E01-REQ-06 with 100 failures the right password is a wrong one here too, after one calculation`() {
        screen.accounts.failedPasswordChecks[VITOR] = 100

        assertNothingChanges {
            assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD))
        }

        assertEquals(1, screen.passwordHasher.count)
        assertEquals(101, screen.accounts.failedPasswordChecks[VITOR])
        assertEquals(1, screen.failedSignIns.size)
    }

    @Test
    fun `AD-31 a password changed during the calculation changes no role`() {
        screen.passwordHasher.whileMatching = { screen.accounts.changePassword(screen.vitor, PasswordHash("nova")) }

        assertNothingChanges {
            assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD))
        }
    }

    @Test
    fun `the role of reviewer ignores the password, also during the wait`() {
        failFiveTimes()

        val given = lastChangeOf(screen.change(ana, REVIEWER, null, password = WRONG_PASSWORD))
        assertTrue(screen.change(ana, null, given) is Found)

        assertEquals(5, screen.failedSignIns.size)
    }

    @Test
    fun `E01-REQ-28 the only administrator does not lose the role, and the second one can leave`() {
        assertNothingChanges {
            listOf(null, REVIEWER).forEach {
                assertEquals(LastAdministrator, screen.change(screen.vitor, it, null, password = RIGHT_PASSWORD))
            }
        }
        val rita = screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD) as Found
        assertFalse(rita.account.isOnlyAdministrator)

        assertEquals(null, (screen.change(screen.vitor, null, null, password = RIGHT_PASSWORD) as Found).account.role)

        assertEquals(mapOf(ana to ADMINISTRATOR), screen.accounts.roles.toMap())
    }

    @Test
    fun `a change seen too long ago is refused before the password, and counts no failure`() {
        val rita = screen.account("rita@exemplo.com", role = ADMINISTRATOR)

        assertNothingChanges {
            listOf(null, WRONG_PASSWORD, RIGHT_PASSWORD).forEach {
                assertEquals(AlreadyChanged, screen.change(rita, null, UUID.randomUUID(), password = it))
                assertEquals(AlreadyChanged, screen.change(ana, ADMINISTRATOR, UUID.randomUUID(), password = it))
            }
        }

        assertEquals(0, screen.failedSignIns.size + screen.passwordHasher.count)
    }

    @Test
    fun `the same request with the role of administrator again asks for the password, and changes once`() {
        val first = lastChangeOf(screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD))

        assertNothingChanges {
            assertEquals(first, lastChangeOf(screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD)))
            assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = WRONG_PASSWORD))
        }
    }

    @Test
    fun `who loses the role while the change waits for the lock changes nothing`() {
        val rita = screen.account("rita@exemplo.com", role = ADMINISTRATOR)
        beforeTheLock { screen.change(screen.vitor, null, null, by = rita, password = RIGHT_PASSWORD) }

        assertEquals(NotAdministrator, screen.change(rita, null, null, password = RIGHT_PASSWORD))

        assertEquals(mapOf(rita to ADMINISTRATOR), screen.accounts.roles.toMap())
        assertEquals(1, screen.roleHistory.changes.size)
    }

    @Test
    fun `an account that becomes administrator before the lock is not changed without the password`() {
        beforeTheLock { screen.change(ana, ADMINISTRATOR, null, password = RIGHT_PASSWORD) }

        assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, null))

        assertEquals(ADMINISTRATOR, screen.accounts.roles[ana])
        assertEquals(1, screen.roleHistory.changes.size)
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
        val withPassword = RequestedRoleText(
            "${ana.value}", WrittenValue("ADMINISTRATOR"), WrittenValue(null), WrittenValue(WRONG_PASSWORD),
        )
        val unreadable = RequestedRoleText("abc", null, null, null)

        assertNothingChanges {
            listOf(good, withPassword, unreadable).forEach { text ->
                assertEquals(NoSession, screen.send(text, token = null))
                assertEquals(NoSession, screen.send(text, token = SessionToken("outra")))
                listOf(null, REVIEWER).forEach { assertEquals(NotAdministrator, screen.send(text, role = it)) }
                assertEquals(NotAdministrator, screen.send(text, by = ana, role = REVIEWER))
            }
        }
        assertEquals(0, screen.failedSignIns.size)
    }

    @Test
    fun `a change that ends while this one waits for the account is the one that counts`() {
        beforeTheLock { screen.change(ana, REVIEWER, null, by = another) }

        assertEquals(AlreadyChanged, screen.change(ana, REVIEWER, null))

        assertEquals(1, screen.roleHistory.changes.size)
    }

    private val another = AccountId(UUID.randomUUID())

    /** Outro pedido termina enquanto o próximo espera a trava. */
    private fun beforeTheLock(action: () -> Unit) {
        screen.accounts.beforeLocking = {
            screen.accounts.beforeLocking = {}
            action()
        }
    }

    private fun failFiveTimes() =
        repeat(5) { assertEquals(PasswordWrong, screen.change(ana, ADMINISTRATOR, null, password = WRONG_PASSWORD)) }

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

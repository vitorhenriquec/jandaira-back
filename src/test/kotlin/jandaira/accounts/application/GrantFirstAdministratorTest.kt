package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.application.GrantAdministratorResult.AccountNotFound
import jandaira.accounts.application.GrantAdministratorResult.AlreadyAdministrator
import jandaira.accounts.application.GrantAdministratorResult.EmailNotConfirmed
import jandaira.accounts.application.GrantAdministratorResult.Granted
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChangeAuthor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class GrantFirstAdministratorTest {
    private val accounts = InMemoryAccounts()
    private val roleHistory = InMemoryRoleHistory()
    private val clock = ManualClock()
    private val grantFirstAdministrator = GrantFirstAdministrator(accounts, roleHistory, clock)

    @Test
    fun `gives the role to a confirmed account and writes who, when, before and after`() {
        val ana = confirmedAccount("ana@exemplo.com")
        clock.advance(Duration.ofMinutes(3))

        assertEquals(Granted, grantFirstAdministrator.execute(" ANA@exemplo.com "))

        assertEquals(Role.ADMINISTRATOR, accounts.roles[ana])
        val change = roleHistory.changes.single()
        assertEquals(ana, change.account)
        assertNull(change.before)
        assertEquals(Role.ADMINISTRATOR, change.after)
        assertEquals(clock.instant(), change.changedAt)
        assertEquals(RoleChangeAuthor.System("grant-administrator"), change.author)
    }

    @Test
    fun `the second time says the account already has the role, and the history keeps one line`() {
        confirmedAccount("ana@exemplo.com")
        grantFirstAdministrator.execute("ana@exemplo.com")

        assertEquals(AlreadyAdministrator, grantFirstAdministrator.execute("ana@exemplo.com"))

        assertEquals(1, roleHistory.changes.size)
    }

    @Test
    fun `another command that gave the role in the meantime leaves one line in the history`() {
        val ana = confirmedAccount("ana@exemplo.com")
        accounts.beforeLocking = { accounts.roles[ana] = Role.ADMINISTRATOR }

        assertEquals(AlreadyAdministrator, grantFirstAdministrator.execute("ana@exemplo.com"))

        assertTrue(roleHistory.changes.isEmpty())
    }

    @Test
    fun `a role given by the screen in the meantime is the one before in the history`() {
        val ana = confirmedAccount("ana@exemplo.com")
        accounts.beforeLocking = { accounts.roles[ana] = Role.REVIEWER }

        assertEquals(Granted, grantFirstAdministrator.execute("ana@exemplo.com"))

        assertEquals(Role.ADMINISTRATOR, accounts.roles[ana])
        assertEquals(Role.REVIEWER, roleHistory.changes.single().before)
    }

    @Test
    fun `refuses an account that has not confirmed the e-mail, and changes nothing`() {
        val ana = account("ana@exemplo.com")

        assertEquals(EmailNotConfirmed, grantFirstAdministrator.execute("ana@exemplo.com"))

        assertNull(accounts.roles[ana])
        assertTrue(roleHistory.changes.isEmpty())
    }

    @Test
    fun `refuses an e-mail without an account, or that is not an e-mail, and changes nothing`() {
        confirmedAccount("ana@exemplo.com")

        listOf("bia@exemplo.com", "ana@exemplo", "", "   ").forEach {
            assertEquals(AccountNotFound, grantFirstAdministrator.execute(it), it)
        }

        assertTrue(accounts.roles.isEmpty())
        assertTrue(roleHistory.changes.isEmpty())
    }

    private fun confirmedAccount(email: String): AccountId =
        account(email).also { accounts.confirmEmail(it, clock.instant()) }

    private fun account(email: String): AccountId {
        val name = (PersonName.check("Ana Souza") as Accepted).value
        val address = (Email.check(email) as Accepted).value
        return checkNotNull(accounts.add(name, address, PasswordHash("x")))
    }
}

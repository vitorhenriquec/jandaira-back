package jandaira.accounts.application

import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.SessionToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class ReadAccountRoleTest {
    private val screen = RoleScreenFixture()

    @Test
    fun `brings the account, the role and the last change`() {
        val ana = screen.account("ana@exemplo.com")
        val before = (screen.read("${ana.value}") as Found).account
        assertEquals(listOf(ana, "Ana Souza", "ana@exemplo.com"), listOf(before.id, before.name, before.email))
        assertNull(before.role)
        assertNull(before.lastRoleChange)

        screen.change(ana, Role.REVIEWER, null)

        val after = (screen.read("${ana.value}") as Found).account
        assertEquals(Role.REVIEWER, after.role)
        assertEquals(screen.roleHistory.recorded.single().id, after.lastRoleChange)
    }

    @Test
    fun `an account without the e-mail confirmed also opens, and says so`() {
        val davi = screen.account("davi@exemplo.com", isConfirmed = false)

        assertFalse((screen.read("${davi.value}") as Found).account.isEmailConfirmed)
    }

    @Test
    fun `an administrator also opens, and says if no one else has the role`() {
        assertTrue(readOnlyAdministrator(screen.vitor))

        val rita = screen.account("rita@exemplo.com", role = Role.ADMINISTRATOR)

        listOf(rita, screen.vitor).forEach { assertFalse(readOnlyAdministrator(it)) }
        assertFalse(readOnlyAdministrator(screen.account("ana@exemplo.com")))
    }

    private fun readOnlyAdministrator(account: AccountId) =
        (screen.read("${account.value}") as Found).account.isOnlyAdministrator

    @Test
    fun `an unknown account and an unreadable identifier are not found`() {
        listOf("${UUID.randomUUID()}", "abc", "").forEach {
            assertEquals(AccountNotFound, screen.read(it), it)
        }
    }

    @Test
    fun `refuses who cannot see it before looking at the identifier`() {
        val ana = screen.account("ana@exemplo.com")

        listOf("${ana.value}", "abc").forEach { account ->
            assertEquals(NoSession, screen.read(account, token = null))
            assertEquals(NoSession, screen.read(account, token = SessionToken("outra")))
            listOf(null, Role.REVIEWER).forEach { assertEquals(NotAdministrator, screen.read(account, it)) }
        }
    }
}

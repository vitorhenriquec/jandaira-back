package jandaira.accounts.adapters

import io.quarkus.narayana.jta.QuarkusTransaction
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.AccountRoleResult
import jandaira.accounts.application.ChangeAccountRole
import jandaira.accounts.application.GrantAdministratorResult.AccountNotFound
import jandaira.accounts.application.GrantAdministratorResult.AlreadyAdministrator
import jandaira.accounts.application.GrantAdministratorResult.EmailNotConfirmed
import jandaira.accounts.application.GrantAdministratorResult.Granted
import jandaira.accounts.application.GrantFirstAdministrator
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.WrittenValue
import jandaira.accounts.newEmail
import jandaira.eventually
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val INSUFFICIENT_PRIVILEGE = "42501"
private const val RESTRICT_VIOLATION = "23001"
private const val FOREIGN_KEY_VIOLATION = "23503"

/** O caso de uso do comando, com o banco de verdade: o papel, o histórico e o que o usuário da API não pode. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class GrantFirstAdministratorDatabaseTest {
    @Inject
    lateinit var grantFirstAdministrator: GrantFirstAdministrator

    @Inject
    lateinit var changeAccountRole: ChangeAccountRole

    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Test
    fun `a confirmed account gets the role and one line of history, by the System`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)

        assertEquals(Granted, grantFirstAdministrator.execute(email))

        assertEquals("ADMINISTRATOR", accounts.roleOf(email))
        val line = accounts.roleHistoryOf(email).single()
        assertNull(line.roleBefore)
        assertEquals("ADMINISTRATOR", line.roleAfter)
        assertEquals(clock.instant(), line.changedAt)
        assertNull(line.changedBy)
        assertEquals("grant-administrator", line.changedBySystem)
    }

    @Test
    fun `the second time says it already is, and the history keeps one line`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        grantFirstAdministrator.execute(email)

        assertEquals(AlreadyAdministrator, grantFirstAdministrator.execute(email))

        assertEquals(1, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `two commands at the same time write one line of history`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)

        val results = Executors.newFixedThreadPool(2).use { pool ->
            pool.invokeAll(List(2) { Callable { grantFirstAdministrator.execute(email) } }).map { it.get() }
        }

        assertEquals(setOf(Granted, AlreadyAdministrator), results.toSet())
        assertEquals(1, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `a command that waits for the screen still gives the role, and the history keeps both changes`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        val administrator = SessionToken(createAdministrator(accounts))
        val text = RequestedRoleText(accounts.accountIdOf(email), WrittenValue("REVIEWER"), WrittenValue(null))

        val network = ClientNetwork(byteArrayOf(10, 0, 0, 1))

        val result = Executors.newSingleThreadExecutor().use { pool ->
            // A troca pela tela segura a conta até o comando estar esperando por ela.
            QuarkusTransaction.requiringNew().call {
                assertTrue(changeAccountRole.execute(administrator, text, network) is AccountRoleResult.Found)
                val command = pool.submit(Callable { grantFirstAdministrator.execute(email) })
                eventually("o comando esperar a conta") { accounts.countWaitingForALock().takeIf { it > 0 } }
                command
            }.get()
        }

        assertEquals(Granted, result)
        assertEquals("ADMINISTRATOR", accounts.roleOf(email))
        val history = accounts.roleHistoryOf(email)
        assertEquals(listOf(null to "REVIEWER", "REVIEWER" to "ADMINISTRATOR"), history.map { it.roleBefore to it.roleAfter })
        assertEquals(listOf(null, "grant-administrator"), history.map { it.changedBySystem })
    }

    @Test
    fun `an account without the e-mail confirmed is refused, with no role nor history`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        assertEquals(EmailNotConfirmed, grantFirstAdministrator.execute(email))

        assertNull(accounts.roleOf(email))
        assertTrue(accounts.roleHistoryOf(email).isEmpty())
    }

    @Test
    fun `an e-mail without an account, or out of the format, is refused`() {
        listOf(newEmail(), "ana@exemplo", "").forEach {
            assertEquals(AccountNotFound, grantFirstAdministrator.execute(it), it)
        }
    }

    @Test
    fun `the user of the API cannot change the history, which a trigger refuses`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        grantFirstAdministrator.execute(email)

        val refusal = assertThrows(SQLException::class.java) {
            accounts.executeAsTheApi("UPDATE accounts.role_history SET role_after = 'REVIEWER'")
        }

        assertEquals(RESTRICT_VIOLATION, refusal.sqlState)
        assertTrue(refusal.message.orEmpty().contains("O histórico de papéis só cresce"), refusal.message)
        assertEquals("ADMINISTRATOR", accounts.roleHistoryOf(email).single().roleAfter)
    }

    @Test
    fun `the user of the API cannot erase the history`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        grantFirstAdministrator.execute(email)

        listOf("DELETE FROM accounts.role_history", "TRUNCATE accounts.role_history").forEach { sql ->
            val refusal = assertThrows(SQLException::class.java) { accounts.executeAsTheApi(sql) }
            assertEquals(INSUFFICIENT_PRIVILEGE, refusal.sqlState, sql)
        }
        assertEquals(1, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `the user of the API deletes an account without role history, and the history keeps the one with it`() {
        val withoutHistory = newEmail()
        val withHistory = newEmail()
        createConfirmedAccount(accounts, withoutHistory)
        createConfirmedAccount(accounts, withHistory)
        grantFirstAdministrator.execute(withHistory)

        accounts.executeAsTheApi("DELETE FROM accounts.accounts WHERE id = '${accounts.accountIdOf(withoutHistory)}'")
        val refusal = assertThrows(SQLException::class.java) {
            accounts.executeAsTheApi("DELETE FROM accounts.accounts WHERE id = '${accounts.accountIdOf(withHistory)}'")
        }

        assertEquals(0, accounts.countAccountsWith(withoutHistory))
        assertEquals(FOREIGN_KEY_VIOLATION, refusal.sqlState)
        assertEquals(1, accounts.roleHistoryOf(withHistory).size)
    }

    @Test
    fun `the database refuses a role it does not know and a line without exactly one author`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        val account = accounts.accountIdOf(email)

        listOf(
            "UPDATE accounts.accounts SET role = 'AUTHOR' WHERE id = '$account'",
            """
            INSERT INTO accounts.role_history (account_id, role_after, changed_at)
            VALUES ('$account', 'ADMINISTRATOR', now())
            """,
            """
            INSERT INTO accounts.role_history (account_id, role_after, changed_at, changed_by, changed_by_system)
            VALUES ('$account', 'ADMINISTRATOR', now(), '$account', 'grant-administrator')
            """,
        ).forEach { sql ->
            assertThrows(SQLException::class.java, { accounts.executeAsTheApi(sql) }, sql)
        }
        assertNull(accounts.roleOf(email))
    }
}

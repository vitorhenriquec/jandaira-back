package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.GrantAdministratorResult.AccountNotFound
import jandaira.accounts.application.GrantAdministratorResult.AlreadyAdministrator
import jandaira.accounts.application.GrantAdministratorResult.EmailNotConfirmed
import jandaira.accounts.application.GrantAdministratorResult.Granted
import jandaira.accounts.application.GrantFirstAdministrator
import jandaira.accounts.createAccount
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.newEmail
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val INSUFFICIENT_PRIVILEGE = "42501"

/** O caso de uso do comando, com o banco de verdade: o papel, o histórico e o que o usuário da API não pode. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class GrantFirstAdministratorDatabaseTest {
    @Inject
    lateinit var grantFirstAdministrator: GrantFirstAdministrator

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
    fun `the user of the API cannot change nor erase the history`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)
        grantFirstAdministrator.execute(email)

        listOf(
            "UPDATE accounts.role_history SET role_after = 'REVIEWER'",
            "DELETE FROM accounts.role_history",
            "TRUNCATE accounts.role_history",
        ).forEach { sql ->
            val refusal = assertThrows(SQLException::class.java) { accounts.executeAsTheApi(sql) }
            assertEquals(INSUFFICIENT_PRIVILEGE, refusal.sqlState, sql)
        }
        assertEquals("ADMINISTRATOR", accounts.roleHistoryOf(email).single().roleAfter)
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

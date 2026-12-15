package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.confirmEmail
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.eventually
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A conta guarda quando mudou: o gatilho do banco alcança o Hibernate e o SQL nativo. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AccountTimestampsTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    private val mailbox = Mailbox()

    @Test
    fun `the account keeps when it last changed, never empty`() {
        assertEquals("timestamp with time zone NO", accounts.accountColumnType("updated_at"))
    }

    @Test
    fun `confirming the e-mail through Hibernate moves updated_at and keeps created_at`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val code = mailbox.first(email).code
        eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }
        val before = accounts.timestampsOf(email)

        confirmEmail(code).then().statusCode(204)

        val after = accounts.timestampsOf(email)
        assertTrue(after.updatedAt > before.updatedAt, "updated_at ${before.updatedAt} -> ${after.updatedAt}")
        assertEquals(before.createdAt, after.createdAt)
    }

    @Test
    fun `a native UPDATE moves updated_at and keeps created_at`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val before = accounts.timestampsOf(email)

        accounts.renameNatively(email, "Ana Lima")

        val after = accounts.timestampsOf(email)
        assertTrue(after.updatedAt > before.updatedAt, "updated_at ${before.updatedAt} -> ${after.updatedAt}")
        assertEquals(before.createdAt, after.createdAt)
    }
}

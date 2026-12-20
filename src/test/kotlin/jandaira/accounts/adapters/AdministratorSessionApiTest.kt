package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.application.GrantFirstAdministrator
import jandaira.accounts.createAccount
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.newEmail
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Test

/** O papel vem do banco a cada pedido (AD-16): o cookie leva só o código da sessão. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AdministratorSessionApiTest {
    @Inject
    lateinit var grantFirstAdministrator: GrantFirstAdministrator

    @Inject
    lateinit var accounts: AccountsDatabase

    @Test
    fun `the open session is an administrator on the next request, without signing in again`() {
        val email = newEmail()
        val token = createConfirmedAccount(accounts, email)
        readSession(token).then().statusCode(200).body("administrator", equalTo(false))

        grantFirstAdministrator.execute(email)

        readSession(token).then().statusCode(200).body("administrator", equalTo(true)).body("reviewer", equalTo(false))
        signIn(email).then().statusCode(201).body("administrator", equalTo(true)).body("reviewer", equalTo(false))
    }

    @Test
    fun `an account without the role is not an administrator, from the sign-up on`() {
        val email = newEmail()

        val token = createAccount(email = email).then().statusCode(201).body("administrator", equalTo(false))
            .body("reviewer", equalTo(false)).extract().cookie(SESSION_COOKIE)

        readSession(token).then().statusCode(200).body("administrator", equalTo(false))
        signIn(email).then().statusCode(201).body("administrator", equalTo(false))
    }
}

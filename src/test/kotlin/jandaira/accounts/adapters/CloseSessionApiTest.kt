package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.application.SessionTokens
import jandaira.accounts.closeSession
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.readSession
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class CloseSessionApiTest {
    @Inject
    lateinit var database: AccountsDatabase

    @Inject
    lateinit var sessionTokens: SessionTokens

    @Test
    fun `signing out closes the session and erases it from the database`() {
        val email = newEmail()
        val token = createAccount(email = email).cookie(SESSION_COOKIE)

        assertSignedOut(closeSession(token))

        val reuse = readSession(token)
        reuse.then().statusCode(204)
        assertEquals("", reuse.body.asString())
        assertEquals(0, database.countSessionsOf(email))
    }

    @Test
    fun `signing out without an open session is not an error`() {
        val closed = createAccount().cookie(SESSION_COOKIE)
        closeSession(closed)

        listOf(null, "", "inventado", closed).forEach { token -> assertSignedOut(closeSession(token)) }
    }

    @Test
    fun `signing out keeps the other session of the same account open`() {
        val email = newEmail()
        val token = createAccount(email = email).cookie(SESSION_COOKIE)
        val otherToken = sessionTokens.generate()
        database.openAnotherSession(email, sessionTokens.hash(otherToken).bytes)

        assertSignedOut(closeSession(token))

        readSession(token).then().statusCode(204)
        readSession(otherToken.value).then().statusCode(200).body("accountName", equalTo("Ana Souza"))
    }

    @Test
    fun `refuses signing out without the CSRF protection and keeps the session open`() {
        val token = createAccount().cookie(SESSION_COOKIE)

        val response = given().cookie(SESSION_COOKIE, token).delete("/api/v1/session")

        response.then().statusCode(403).contentType("application/problem+json").body("status", equalTo(403))
        assertEquals(emptyList<String>(), response.headers.getValues("Set-Cookie"))
        readSession(token).then().statusCode(200)
    }

    /** O navegador só troca um cookie "__Host-" por outro com as mesmas proteções. */
    private fun assertSignedOut(response: Response) {
        response.then().statusCode(204).header("Cache-Control", "no-store")
        assertEquals("", response.body.asString())
        val cookie = response.detailedCookie(SESSION_COOKIE)
        assertEquals("", cookie.value)
        assertEquals(0, cookie.maxAge)
        assertEquals("/", cookie.path)
        assertEquals("Lax", cookie.sameSite)
        assertTrue(cookie.isSecured && cookie.isHttpOnly && !cookie.hasDomain())
    }
}

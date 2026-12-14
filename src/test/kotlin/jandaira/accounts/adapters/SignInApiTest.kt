package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class SignInApiTest {
    @Inject
    lateinit var database: AccountsDatabase

    @Test
    fun `the right e-mail and password open the account`() {
        val email = newEmail()
        val accountId = createAccount(email = email).jsonPath().getString("accountId")

        listOf(email, "${email.uppercase()} ").forEach { written ->
            val response = signIn(written)
            response.then().statusCode(201).header("Cache-Control", "no-store")
                .body("accountId", equalTo(accountId)).body("accountName", equalTo("Ana Souza"))
            readSession(response.cookie(SESSION_COOKIE)).then().statusCode(200)
                .body("accountId", equalTo(accountId)).body("accountName", equalTo("Ana Souza"))
        }
    }

    @Test
    fun `an accented password opens the account however the device writes it`() {
        val email = newEmail()
        createAccount(email = email, password = "Bolaé#73 fim").then().statusCode(201)
        signIn(email, "Bolaé#73 fim").then().statusCode(201)
    }

    @Test
    fun `the cookie has the same protections as the one from the sign-up`() {
        val email = newEmail()
        val fromSignUp = createAccount(email = email).detailedCookie(SESSION_COOKIE)
        val fromSignIn = signIn(email).detailedCookie(SESSION_COOKIE)

        assertNotEquals(fromSignUp.value, fromSignIn.value)
        assertEquals(
            fromSignUp.toString().replace(fromSignUp.value, "código"),
            fromSignIn.toString().replace(fromSignIn.value, "código"),
        )
    }

    @Test
    fun `every refusal is the same answer, without a cookie or a session`() {
        val email = newEmail()
        val open = createAccount(email = email).cookie(SESSION_COOKIE)
        val before = database.countSessions()

        val refusals = listOf(
            signIn(newEmail(), token = open),
            signIn(email, "Bola#73fin", open),
            signIn(email, "curta", open),
            signIn(email, "", open),
            signIn(email, null, open),
            signIn("ana@exemplo", token = open),
            signIn("", token = open),
            signIn(null, token = open),
            signIn("ana\u0000@exemplo.com", token = open),
        )

        refusals.forEach { refusal ->
            assertEquals(wholeAnswer(refusals.first()), wholeAnswer(refusal))
            assertFalse(refusal.headers.hasHeaderWithName("Set-Cookie"))
        }
        refusals.first().then().statusCode(401).contentType("application/problem+json")
            .header("Cache-Control", "no-store").body("status", equalTo(401)).body("errors", equalTo(emptyList<Any>()))
        assertEquals(before, database.countSessions())
        readSession(open).then().statusCode(200)
    }

    @Test
    fun `two browsers keep their own sessions, with different codes`() {
        val email = newEmail()
        createAccount(email = email)
        val tokens = List(2) { signIn(email).cookie(SESSION_COOKIE) }

        assertNotEquals(tokens[0], tokens[1])
        tokens.forEach { readSession(it).then().statusCode(200) }
        assertEquals(3, database.countSessionsOf(email))
    }

    @Test
    fun `another person signing in erases the session that was open in this browser, and only that one`() {
        val ana = newEmail()
        val bia = newEmail()
        createAccount(name = "Bia Lima", email = bia)
        val inThisBrowser = createAccount(email = ana).cookie(SESSION_COOKIE)
        val inAnotherBrowser = signIn(ana).cookie(SESSION_COOKIE)

        val opened = signIn(bia, token = inThisBrowser)

        opened.then().statusCode(201).body("accountName", equalTo("Bia Lima"))
        readSession(inThisBrowser).then().statusCode(204)
        readSession(inAnotherBrowser).then().statusCode(200).body("accountName", equalTo("Ana Souza"))
        assertEquals(1, database.countSessionsOf(ana))
    }

    @Test
    fun `the same person signing in again replaces her session in this browser`() {
        val email = newEmail()
        val previous = createAccount(email = email).cookie(SESSION_COOKIE)

        val opened = signIn(email, token = previous).cookie(SESSION_COOKIE)

        readSession(previous).then().statusCode(204)
        readSession(opened).then().statusCode(200)
        assertEquals(1, database.countSessionsOf(email))
    }

    @Test
    fun `refuses signing in without the CSRF protection and opens nothing`() {
        val email = newEmail()
        createAccount(email = email)
        val response = given().contentType(ContentType.JSON)
            .body(mapOf("email" to email, "password" to VALID_PASSWORD)).post("/api/v1/session")

        response.then().statusCode(403).contentType("application/problem+json")
        assertFalse(response.headers.hasHeaderWithName("Set-Cookie"))
        assertEquals(1, database.countSessionsOf(email))
    }

    @Test
    fun `refuses a sending without content`() {
        listOf("", "null", "[]", "{").forEach { body ->
            given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body(body).post("/api/v1/session")
                .then().statusCode(400).contentType("application/problem+json")
        }
    }

    private fun wholeAnswer(response: Response) = listOf(
        response.statusLine,
        response.headers.filter { it.name != "Date" }.map { "${it.name}: ${it.value}" },
        response.body.asString(),
    )
}

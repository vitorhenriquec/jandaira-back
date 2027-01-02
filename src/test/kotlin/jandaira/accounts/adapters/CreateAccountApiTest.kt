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
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class CreateAccountApiTest {
    @Inject
    lateinit var database: AccountsDatabase

    @Test
    fun `a valid sign-up creates the account and opens the session`() {
        val response = createAccount(name = " Ana Souza ")

        response.then().statusCode(201).body("accountName", equalTo("Ana Souza")).header("Cache-Control", "no-store")
        readSession(response.cookie(SESSION_COOKIE)).then()
            .statusCode(200).body("accountName", equalTo("Ana Souza")).header("Cache-Control", "no-store")
    }

    @Test
    fun `without an open session there is no account data`() {
        listOf(null, "", "inventado").forEach { token ->
            val response = readSession(token)
            response.then().statusCode(204).header("Cache-Control", "no-store")
            assertEquals("", response.body.asString())
        }
    }

    @Test
    fun `the session cookie is protected and has no deadline`() {
        val cookie = createAccount().detailedCookie(SESSION_COOKIE)

        assertTrue(cookie.isHttpOnly)
        assertTrue(cookie.isSecured)
        assertEquals("Lax", cookie.sameSite)
        assertEquals("/", cookie.path)
        assertFalse(cookie.hasDomain())
        assertFalse(cookie.hasMaxAge())
        assertFalse(cookie.hasExpiryDate())
        assertEquals(32, Base64.getUrlDecoder().decode(cookie.value).size)
    }

    @Test
    fun `refuses each bad field with its own code and creates nothing`() {
        val before = database.countAccounts()

        assertRefused(createAccount(name = " "), "name" to "REQUIRED")
        assertRefused(createAccount(name = null), "name" to "REQUIRED")
        assertRefused(createAccount(name = "a".repeat(121)), "name" to "TOO_LONG")
        assertRefused(createAccount(name = "Ana\u0000"), "name" to "INVALID_CHARACTER")
        assertRefused(createAccount(email = ""), "email" to "REQUIRED")
        assertRefused(createAccount(email = "ana@exemplo"), "email" to "INCOMPLETE")
        assertRefused(createAccount(email = "a".repeat(250) + "@exemplo.com"), "email" to "TOO_LONG")
        assertRefused(createAccount(password = null), "password" to "REQUIRED")
        assertRefused(createAccount("", "", ""), "name" to "REQUIRED", "email" to "REQUIRED", "password" to "REQUIRED")

        assertEquals(before, database.countAccounts())
    }

    @Test
    fun `refuses a sending without content`() {
        listOf("", "null", "[]", "{").forEach { body ->
            val response = given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body(body)
                .post("/api/v1/accounts")
            assertProblem(response, 400)
        }
    }

    @Test
    fun `refuses a password outside the rule even when sent straight to the API`() {
        val codesByPassword = mapOf(
            "Bola#73" to listOf("TOO_SHORT"),
            "bola#73fim" to listOf("MISSING_UPPERCASE"),
            "BOLA#73FIM" to listOf("MISSING_LOWERCASE"),
            "Bola#sedfi" to listOf("MISSING_DIGIT"),
            "Bolas73fim" to listOf("MISSING_SYMBOL"),
            "Bolas 73fi" to listOf("MISSING_SYMBOL"),
            "Bolaé73fim" to listOf("MISSING_SYMBOL"),
            "bolas73fim" to listOf("MISSING_UPPERCASE", "MISSING_SYMBOL"),
            "Bola#77fim" to listOf("REPEATED_CHARACTER"),
        )
        codesByPassword.forEach { (password, codes) ->
            val response = createAccount(password = password)
            assertRefused(response, *codes.map { "password" to it }.toTypedArray())
            assertFalse(response.body.asString().contains(password), "a senha voltou na resposta")
        }
    }

    @Test
    fun `accepts accents and spaces in the password`() {
        listOf("Aa#73bcdef", "Bolaé#73 fim").forEach { createAccount(password = it).then().statusCode(201) }
    }

    @Test
    fun `the same e-mail never creates a second account`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val accounts = database.countAccounts()
        val sessions = database.countSessions()

        listOf(email, email.uppercase(), "$email ").forEach { repeated ->
            val response = createAccount(email = repeated)
            assertProblem(response, 409, "email" to "ALREADY_USED")
            assertFalse(response.headers.hasHeaderWithName("Set-Cookie"))
        }
        assertEquals(accounts, database.countAccounts())
        assertEquals(sessions, database.countSessions())
    }

    @Test
    fun `creating an account closes the one that was open in this browser, and a refusal closes nobody`() {
        val ana = newEmail()
        val previous = createAccount(email = ana).cookie(SESSION_COOKIE)

        createAccount(email = ana, token = previous).then().statusCode(409)
        createAccount(password = "curta", token = previous).then().statusCode(422)
        readSession(previous).then().statusCode(200)

        val opened = createAccount(name = "Bia Lima", token = previous)
        readSession(previous).then().statusCode(204)
        readSession(opened.cookie(SESSION_COOKIE)).then().statusCode(200).body("accountName", equalTo("Bia Lima"))
        assertEquals(0, database.countSessionsOf(ana))
    }

    @Test
    fun `two sign-ups at the same time create a single account`() {
        val email = newEmail()
        val statuses = Executors.newFixedThreadPool(8).use { pool ->
            pool.invokeAll(List(8) { Callable { createAccount(email = email).statusCode } }).map { it.get() }
        }
        assertEquals(listOf(201) + List(7) { 409 }, statuses.sorted())
    }

    @Test
    fun `the same password becomes two different Argon2id hashes`() {
        val hashes = List(2) { newEmail() }.map { email ->
            createAccount(email = email).then().statusCode(201)
            database.passwordHashOf(email)
        }

        hashes.forEach { assertIsArgon2idOf(VALID_PASSWORD, it) }
        assertNotEquals(hashes[0], hashes[1])
    }

    @Test
    fun `the database keeps neither the password nor the session code`() {
        val email = newEmail()
        val token = createAccount(email = email).cookie(SESSION_COOKIE)

        val stored = database.everythingAbout(email)

        assertFalse(stored.contains(VALID_PASSWORD))
        assertFalse(stored.contains(token))
        assertEquals(
            setOf(
                "id", "name", "email", "password_hash", "created_at", "email_confirmed_at", "updated_at", "role",
                "failed_password_checks",
            ),
            database.columnsOf("accounts"),
        )
        assertEquals(setOf("token_hash", "account_id", "created_at", "last_used_at"), database.columnsOf("sessions"))
    }

    @Test
    fun `refuses a sign-up without the CSRF protection and stores nothing`() {
        val before = database.countAccounts()
        val response = given().contentType(ContentType.JSON)
            .body(mapOf("name" to "Ana", "email" to newEmail(), "password" to VALID_PASSWORD))
            .post("/api/v1/accounts")

        assertProblem(response, 403)
        assertEquals(before, database.countAccounts())
    }

    private fun assertRefused(response: Response, vararg errors: Pair<String, String>) =
        assertProblem(response, 422, *errors)

    private fun assertProblem(response: Response, status: Int, vararg errors: Pair<String, String>) {
        response.then().statusCode(status).contentType("application/problem+json").body("status", equalTo(status))
        val received = response.jsonPath().getList<Map<String, String>>("errors")
            .map { it.getValue("field") to it.getValue("code") }
        assertEquals(errors.toList(), received)
    }

    private fun assertIsArgon2idOf(password: String, encoded: String) {
        val parts = encoded.split('$')
        assertEquals(listOf("", "argon2id", "v=19", "m=19456,t=2,p=1"), parts.take(4))
        val (salt, hash) = parts.drop(4).map { Base64.getDecoder().decode(it) }
        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(19_456).withIterations(2).withParallelism(1).withSalt(salt).build(),
        )
        val expected = ByteArray(hash.size).also { generator.generateBytes(password.toByteArray(), it) }
        assertEquals(16, salt.size)
        assertArrayEquals(expected, hash)
    }
}

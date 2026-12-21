package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.PasswordResetRow
import jandaira.accounts.PASSWORD_RESET_COOKIE
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readSession
import jandaira.accounts.requestConfirmationEmail
import jandaira.accounts.requestPasswordResetCode
import jandaira.accounts.signIn
import jandaira.accounts.wholeAnswer
import jandaira.events.EventsDatabase
import jandaira.eventually
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.math.abs

private const val NEW_PASSWORD = "Nuvem#82kt"
private val FIFTEEN_MINUTES_AND_ONE_SECOND: Duration = Duration.ofMinutes(15).plusSeconds(1)

/** "Esqueci a senha" pela API, com o worker e o Mailpit de verdade. Cada teste usa a própria conta. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PasswordResetApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }

    @AfterEach
    fun acceptEmailsAgain() = mailbox.refuseRecipients(false)

    @Test
    fun `E01-REQ-18 a request for an account answers 202 without body, and records the request and the event`() {
        val email = newAccountEmail()

        val response = requestPasswordResetCode(" ${email.uppercase()} ")

        response.then().statusCode(202).header("Cache-Control", "no-store")
        assertEquals("", response.body.asString())
        val request = eventually("gravar o pedido") { steps.requestsOf(email).singleOrNull() }
        assertEquals(accounts.accountIdOf(email), request.accountId)
        val event = events.eventsAbout(request.id).single()
        assertEquals(PASSWORD_RESET_REQUESTED, event.type)
        assertEquals(request.id.toString() to request.id.toString(), event.itemId to event.actorId)
        steps.receiveCode(email)
    }

    @Test
    fun `E01-REQ-41 an e-mail without an account gets the same answer, records the same, and gets no message`() {
        val withAccount = requestPasswordResetCode(newAccountEmail())
        val unknown = newEmail()

        val withoutAccount = requestPasswordResetCode(unknown)

        assertEquals(withAccount.statusCode, withoutAccount.statusCode)
        assertEquals(withAccount.body.asString(), withoutAccount.body.asString())
        assertEquals(headersOf(withAccount), headersOf(withoutAccount))
        val request = steps.requestsOf(unknown).single()
        assertNull(request.accountId)
        val event = eventually("o worker tratar o evento") {
            events.eventsAbout(request.id).single().takeIf { it.handledAt != null }
        }
        assertEquals(PASSWORD_RESET_REQUESTED, event.type)
        assertNotNull(steps.requestsOf(unknown).single().discardedAt)
        assertNull(steps.requestsOf(unknown).single().codeHmac)
        assertEquals(0, mailbox.count(unknown))
    }

    @Test
    fun `E01-REQ-41 the answer does not wait for the sending, and the medians of 20 requests differ by less than 50 ms`() {
        // Uma conta por pedido: a mesma só pode pedir de novo depois de 1 minuto.
        val withAccount = List(23) { newAccountEmail() }
        repeat(3) {
            requestPasswordResetCode(withAccount[it]).then().statusCode(202)
            requestPasswordResetCode(newEmail()).then().statusCode(202)
        }
        val timesWith = mutableListOf<Long>()
        val timesWithout = mutableListOf<Long>()

        // Intercalados, para uma pausa da JVM não pesar só de um lado.
        repeat(20) {
            timesWith += millisOf { requestPasswordResetCode(withAccount[it + 3]).then().statusCode(202) }
            timesWithout += millisOf { requestPasswordResetCode(newEmail()).then().statusCode(202) }
        }

        val difference = abs(median(timesWith) - median(timesWithout))
        assertTrue(difference < 50, "com conta: $timesWith; sem conta: $timesWithout")
    }

    @Test
    fun `E01-REQ-41 while the e-mail server refuses, the request is still accepted at once`() {
        val email = newAccountEmail()
        mailbox.refuseRecipients(true)

        requestPasswordResetCode(email).then().statusCode(202)

        val request = steps.requestsOf(email).single()
        eventually("tentar enviar") { events.eventsAbout(request.id).single().takeIf { it.attempts > 0 } }
        assertNull(steps.requestsOf(email).single().sentAt)
    }

    @Test
    fun `a malformed e-mail is refused like in the sign-up`() {
        val malformed = "ana-${System.nanoTime()}@exemplo"

        requestPasswordResetCode(malformed).then().statusCode(422).contentType("application/problem+json")
            .body("errors.field", equalTo(listOf("email"))).body("errors.code", equalTo(listOf("INCOMPLETE")))

        assertEquals(emptyList<PasswordResetRow>(), steps.requestsOf(malformed))
    }

    @Test
    fun `E01-REQ-37 the right code gives a Strict cookie of its own and no session`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)

        val response = checkPasswordResetCode(email.uppercase(), "${code.take(3)}-${code.drop(3)}")

        response.then().statusCode(204).header("Cache-Control", "no-store")
        val cookies = response.headers.getValues("Set-Cookie")
        assertEquals(1, cookies.size, "$cookies")
        val cookie = cookies.single()
        assertTrue(cookie.startsWith("$PASSWORD_RESET_COOKIE="), cookie)
        listOf("HttpOnly", "Secure", "SameSite=Strict", "Path=/").forEach { assertTrue(cookie.contains(it), cookie) }
        assertFalse(cookie.contains("Max-Age") || cookie.contains("Expires"), cookie)
        assertEquals(1, accounts.countSessionsOf(email), "só a sessão do cadastro")
    }

    @Test
    fun `E01-REQ-37 a wrong code is 422, and so is any code for an e-mail without an account`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        val unknown = newEmail()
        requestPasswordResetCode(unknown).then().statusCode(202)

        listOf(
            checkPasswordResetCode(email, wrong(code)),
            checkPasswordResetCode(unknown, code),
            checkPasswordResetCode(unknown, "000000"),
        ).forEach {
            it.then().statusCode(422).contentType("application/problem+json").body("title", equalTo("Código inválido"))
            assertNull(it.cookie(PASSWORD_RESET_COOKIE))
        }
        checkPasswordResetCode(email, code).then().statusCode(204)
    }

    @Test
    fun `E01-REQ-41 without any request, with or without an account, there is nothing to try and nothing is recorded`() {
        val answers = listOf(newAccountEmail(), newEmail()).map { email ->
            checkPasswordResetCode(email, "482913").also {
                assertGone(it)
                assertEquals(emptyList<PasswordResetRow>(), steps.requestsOf(email))
            }
        }

        assertEquals(wholeAnswer(answers.first()), wholeAnswer(answers.last()))
    }

    @Test
    fun `E01-REQ-38 a code with 15 minutes and 1 second is gone`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        clock.advance(FIFTEEN_MINUTES_AND_ONE_SECOND)

        assertGone(checkPasswordResetCode(email, code))
    }

    @Test
    fun `E01-REQ-38 a code that already changed the password is gone`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        val permission = steps.permissionOf(checkPasswordResetCode(email, code))
        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)

        assertGone(checkPasswordResetCode(email, code))
    }

    @Test
    fun `E01-REQ-38 only the newest code sent is valid`() {
        val email = newAccountEmail()
        val previous = steps.requestAndReceiveCode(email)
        clock.advance(Duration.ofMinutes(1))
        val newer = steps.requestAndReceiveCode(email, count = 2)

        assertGone(checkPasswordResetCode(email, previous))
        checkPasswordResetCode(email, newer).then().statusCode(204)
    }

    @Test
    fun `E01-REQ-43 changing the password closes the account on every device and opens no session`() {
        val email = newAccountEmail()
        val phone = signIn(email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        val computer = signIn(email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        val permission = steps.permissionFor(email)

        val response = changePasswordByCode(NEW_PASSWORD, permission, computer)

        response.then().statusCode(204).header("Cache-Control", "no-store")
        assertEquals("", response.body.asString())
        val cookies = response.headers.getValues("Set-Cookie")
        assertEquals(setOf(PASSWORD_RESET_COOKIE, SESSION_COOKIE), cookies.map { it.substringBefore('=') }.toSet())
        cookies.forEach { assertTrue(it.contains("Max-Age=0"), it) }
        assertEquals(0, accounts.countSessionsOf(email))
        readSession(phone).then().statusCode(204)
        requestConfirmationEmail(phone).then().statusCode(401)
        signIn(email, VALID_PASSWORD).then().statusCode(401)
        signIn(email, NEW_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-37 a password out of the rule is refused like in the sign-up, and the same permission changes it after`() {
        val email = newAccountEmail()
        val permission = steps.permissionFor(email)

        changePasswordByCode("bola#73fim", permission).then().statusCode(422).contentType("application/problem+json")
            .body("errors.field", equalTo(listOf("password"))).body("errors.code", equalTo(listOf("MISSING_UPPERCASE")))
        signIn(email, VALID_PASSWORD).then().statusCode(201)

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)
        signIn(email, NEW_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-37 15 minutes and 1 second after the right code, the password stays the old one`() {
        val email = newAccountEmail()
        val permission = steps.permissionFor(email)
        clock.advance(FIFTEEN_MINUTES_AND_ONE_SECOND)

        val response = changePasswordByCode(NEW_PASSWORD, permission)

        response.then().statusCode(410).contentType("application/problem+json")
            .body("detail", equalTo("Passaram 15 minutos desde que você usou o código. Peça outro para trocar a senha."))
        assertTrue(response.headers.getValues("Set-Cookie").single().contains("Max-Age=0"))
        signIn(email, NEW_PASSWORD).then().statusCode(401)
        signIn(email, VALID_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `without the permission, or with an invented one, the password does not change`() {
        val email = newAccountEmail()

        changePasswordByCode(NEW_PASSWORD, null).then().statusCode(410)
        changePasswordByCode(NEW_PASSWORD, "inventada").then().statusCode(410)

        signIn(email, VALID_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `AD-31 an account never confirmed has the e-mail confirmed when the password changes`() {
        val email = newAccountEmail()
        assertNull(accounts.emailConfirmedAtOf(email))

        changePasswordByCode(NEW_PASSWORD, steps.permissionFor(email)).then().statusCode(204)

        assertEquals(clock.instant(), accounts.emailConfirmedAtOf(email))
    }

    @Test
    fun `AD-31 after 4 wrong passwords, changing the password allows 5 errors again before the refusal`() {
        val email = newAccountEmail()
        val address = newNetwork()
        repeat(4) { signIn(email, "errada", address = address).then().statusCode(401) }

        changePasswordByCode(NEW_PASSWORD, steps.permissionFor(email)).then().statusCode(204)

        repeat(5) { signIn(email, "errada", address = address).then().statusCode(401) }
        signIn(email, NEW_PASSWORD, address = address).then().statusCode(429)
    }

    @Test
    fun `AD-31 changing the password makes every pending code of the e-mail invalid`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        val permission = steps.permissionOf(checkPasswordResetCode(email, code))
        mailbox.refuseRecipients(true)
        clock.advance(Duration.ofMinutes(1))
        requestPasswordResetCode(email).then().statusCode(202)

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)

        val pending = steps.requestsOf(email).last()
        assertNotNull(pending.replacedAt)
        mailbox.refuseRecipients(false)
        eventually("o worker tratar o evento") { events.eventsAbout(pending.id).single().handledAt }
        assertEquals(1, mailbox.resetMessages(email).size)
    }

    @Test
    fun `every sending needs the CSRF protection`() {
        listOf("requests", "code", "password").forEach {
            given().contentType(ContentType.JSON).body("{}").post("/api/v1/password-reset/$it").then().statusCode(403)
        }
    }

    @Test
    fun `a sending without content is refused`() {
        listOf("requests", "code", "password").forEach {
            given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body("null")
                .post("/api/v1/password-reset/$it").then().statusCode(400).contentType("application/problem+json")
        }
    }

    @Test
    fun `the contract describes the three routes and their answers`() {
        val root = "paths.'/api/v1/password-reset"
        given().accept("application/json").get("/q/openapi").then().statusCode(200)
            .body("$root/requests'.post.responses.keySet()", equalTo(setOf("202", "400", "403", "422", "429")))
            .body("$root/code'.post.responses.keySet()", equalTo(setOf("204", "400", "403", "410", "422")))
            .body("$root/password'.post.responses.keySet()", equalTo(setOf("204", "400", "403", "410", "422")))
            .body("$root/code'.post.requestBody.content.'application/json'", notNullValue())
            .body("$root/requests'.post.parameters.name", equalTo(listOf("X-Jandaira-Request")))
    }

    /** Uma conta nova, sem o e-mail confirmado, com a senha [VALID_PASSWORD]. */
    private fun newAccountEmail(): String = newEmail().also { createAccount(email = it).then().statusCode(201) }

    private fun assertGone(response: Response) {
        response.then().statusCode(410).contentType("application/problem+json").body("title", equalTo("Código inválido"))
        assertNull(response.cookie(PASSWORD_RESET_COOKIE))
    }

    private fun wrong(code: String) = code.map { if (it == '9') '0' else it + 1 }.joinToString("")

    private fun headersOf(response: Response) =
        response.headers.asList().filterNot { it.name == "Date" }.map { it.name to it.value }.toSet()

    private fun millisOf(action: () -> Unit): Long {
        val start = System.nanoTime()
        action()
        return (System.nanoTime() - start) / 1_000_000
    }

    private fun median(values: List<Long>): Long = values.sorted().let { (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
}

package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.closeSession
import jandaira.accounts.confirmEmail
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.readEmailConfirmation
import jandaira.accounts.requestConfirmationEmail
import jandaira.eventually
import jandaira.events.EventsDatabase
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** "Enviar a mensagem de novo" pela API. Cada teste usa a própria conta e só adianta o relógio. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class RequestConfirmationEmailApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    private val mailbox = Mailbox()

    @Test
    fun `a new message arrives with a new link, and the previous link is no longer valid`() {
        val (email, token) = newAccount()
        val previous = mailbox.first(email).code
        eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }
        clock.advance(Duration.ofMinutes(1))

        val response = requestConfirmationEmail(token)

        response.then().statusCode(202).header("Cache-Control", "no-store")
        assertEquals(listOf(CONFIRMATION_REQUESTED, CONFIRMATION_REQUESTED), events.eventsOf(email).map { it.type })
        val newer = eventually("chegar a mensagem nova") { mailbox.all(email).takeIf { it.size == 2 }?.last()?.code }
        readEmailConfirmation(previous).then().statusCode(410)
        readEmailConfirmation(newer).then().statusCode(200)
    }

    @Test
    fun `a second request in less than 1 minute waits the rest of the minute, and the refusal does not count`() {
        val (email, token) = newAccount()
        clock.advance(Duration.ofMinutes(1))
        requestConfirmationEmail(token).then().statusCode(202)
        clock.advance(Duration.ofSeconds(30))

        val refused = requestConfirmationEmail(token)

        assertMustWait(30, refused)
        refused.then().contentType("application/problem+json").header("Cache-Control", "no-store")
            .body("status", equalTo(429))
        assertEquals(2, events.eventsOf(email).size)
        clock.advance(Duration.ofSeconds(29))
        assertMustWait(1, requestConfirmationEmail(token))
        clock.advance(Duration.ofSeconds(1))
        requestConfirmationEmail(token).then().statusCode(202)
    }

    @Test
    fun `the message of the sign-up counts in the limit`() {
        val (email, token) = newAccount()
        clock.advance(Duration.ofSeconds(20))

        assertMustWait(40, requestConfirmationEmail(token))
        assertEquals(1, events.eventsOf(email).size, "só a mensagem do cadastro")
    }

    @Test
    fun `a sixth request in 1 hour waits what is left to complete the hour`() {
        val (_, token) = newAccount()
        repeat(4) { acceptOneMinuteLater(token) }
        clock.advance(Duration.ofMinutes(1))

        // O cadastro, o primeiro dos cinco, foi 5 minutos atrás.
        assertMustWait(55 * 60, requestConfirmationEmail(token))
    }

    @Test
    fun `an eleventh request in 1 day waits what is left to complete the day`() {
        val (email, token) = newAccount()
        repeat(4) { acceptOneMinuteLater(token) }
        clock.advance(Duration.ofHours(1))
        repeat(5) { acceptOneMinuteLater(token) }
        clock.advance(Duration.ofMinutes(1))

        // O cadastro, o primeiro dos dez, foi 70 minutos atrás.
        assertMustWait(24 * 60 * 60 - 70 * 60, requestConfirmationEmail(token))
        assertEquals(10, events.eventsOf(email).size)
    }

    @Test
    fun `two requests at the same time are one accepted and one refused`() {
        val (email, token) = newAccount()
        clock.advance(Duration.ofMinutes(1))

        val statuses = atOnce(2) { requestConfirmationEmail(token).statusCode }

        assertEquals(listOf(202, 429), statuses.sorted())
        assertEquals(2, events.eventsOf(email).size)
    }

    @Test
    fun `an e-mail already confirmed gets 409 and no message`() {
        val (email, token) = newAccount()
        val code = mailbox.first(email).code
        eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }
        confirmEmail(code).then().statusCode(204)
        clock.advance(Duration.ofMinutes(1))

        requestConfirmationEmail(token).then().statusCode(409).contentType("application/problem+json")

        assertEquals(1, events.eventsOf(email).size)
    }

    @Test
    fun `without an open session the answer is 401`() {
        val (email, token) = newAccount()
        closeSession(token).then().statusCode(204)
        clock.advance(Duration.ofMinutes(1))

        listOf(requestConfirmationEmail(), requestConfirmationEmail(token), requestConfirmationEmail("inventado"))
            .forEach { it.then().statusCode(401).contentType("application/problem+json") }

        assertEquals(1, events.eventsOf(email).size)
    }

    @Test
    fun `a request without the CSRF protection is refused`() {
        val (email, token) = newAccount()
        clock.advance(Duration.ofMinutes(1))

        given().cookie(SESSION_COOKIE, token).post("/api/v1/email-confirmation/requests").then().statusCode(403)

        assertEquals(1, events.eventsOf(email).size)
    }

    @Test
    fun `the database keeps the e-mail of the requests only as HMAC`() {
        val before = accounts.confirmationRequests().toSet()
        val (email, token) = newAccount()
        clock.advance(Duration.ofMinutes(1))
        requestConfirmationEmail(token).then().statusCode(202)

        val rows = accounts.confirmationRequests().filter { it !in before }

        assertEquals(2, rows.size)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(email.toByteArray())
        rows.forEach { row ->
            listOf(email, HexFormat.of().formatHex(email.toByteArray()), HexFormat.of().formatHex(sha256))
                .forEach { assertFalse(row.contains(it), row) }
        }
        assertEquals(setOf("id", "email_hmac", "requested_at"), accounts.columnsOf("confirmation_requests"))
        val hmacs = rows.map { Regex("[0-9a-f]{64}").find(it)?.value }.toSet()
        assertEquals(1, hmacs.size, "o mesmo HMAC nos dois pedidos: $rows")
    }

    @Test
    fun `the contract describes the request, the refusal and how long to wait`() {
        val path = "paths.'/api/v1/email-confirmation/requests'.post"
        given().accept("application/json").get("/q/openapi").then().statusCode(200)
            .body("$path.responses.keySet()", equalTo(setOf("202", "401", "403", "409", "429")))
            .body("$path.responses.'429'.content.'application/problem+json'", notNullValue())
            .body("$path.responses.'429'.headers.'Retry-After'.schema.type", equalTo("integer"))
            .body("$path.responses.'429'.headers.'Retry-After'.required", equalTo(true))
            .body("$path.parameters.name", equalTo(listOf("X-Jandaira-Request")))
    }

    /** O e-mail e o código da sessão de uma conta nova. */
    private fun newAccount(): Pair<String, String> {
        val email = newEmail()
        val token = createAccount(email = email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        return email to token
    }

    private fun acceptOneMinuteLater(token: String) {
        clock.advance(Duration.ofMinutes(1))
        requestConfirmationEmail(token).then().statusCode(202)
    }

    private fun assertMustWait(seconds: Int, response: Response) {
        response.then().statusCode(429).header("Retry-After", seconds.toString())
    }

    /** Todos os pedidos saem juntos, cada um na própria linha de execução. */
    private fun <T> atOnce(count: Int, action: (Int) -> T): List<T> {
        val start = CountDownLatch(1)
        Executors.newFixedThreadPool(count).use { threads ->
            val answers = List(count) { index -> threads.submit(Callable { start.await(); action(index) }) }
            start.countDown()
            return answers.map { it.get() }
        }
    }
}

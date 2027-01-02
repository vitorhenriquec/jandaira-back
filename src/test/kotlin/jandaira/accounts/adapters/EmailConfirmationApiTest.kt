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
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.application.SendConfirmationEmail
import jandaira.accounts.application.requestAt
import jandaira.accounts.confirmEmail
import jandaira.accounts.createAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.newEmail
import jandaira.accounts.readEmailConfirmation
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import jandaira.eventually
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val GONE = 410

/** A página do link pela API, com o link lido da mensagem que chegou ao Mailpit. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class EmailConfirmationApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var sendConfirmationEmail: SendConfirmationEmail

    private val mailbox = Mailbox()

    @Test
    fun `opening the link shows the name and the e-mail, and confirms nothing`() {
        val email = newEmail()
        val code = accountWithLink(email, name = "Ana Souza")

        readEmailConfirmation(code).then().statusCode(200)
            .header("Cache-Control", "no-store")
            .body("accountName", equalTo("Ana Souza"))
            .body("accountEmail", equalTo(email))

        assertNull(accounts.emailConfirmedAtOf(email))
        assertNull(accounts.confirmationOf(email)?.usedAt)
        readEmailConfirmation(code).then().statusCode(200)
    }

    @Test
    fun `confirming marks the e-mail and uses up the link, without opening any session`() {
        val email = newEmail()
        val code = accountWithLink(email)
        val sessionsBefore = accounts.countSessionsOf(email)

        val response = confirmEmail(code)

        response.then().statusCode(204).header("Cache-Control", "no-store")
        assertTrue(response.headers.getValues("Set-Cookie").isEmpty(), "confirmar não grava cookie")
        assertEquals(clock.instant(), accounts.emailConfirmedAtOf(email))
        assertEquals(clock.instant(), accounts.confirmationOf(email)?.usedAt)
        assertEquals(sessionsBefore, accounts.countSessionsOf(email), "confirmar não abre sessão")
    }

    @Test
    fun `neither route writes a cookie, also when the link is no longer valid`() {
        val code = accountWithLink(newEmail())

        val responses = listOf(readEmailConfirmation(code), confirmEmail(code), readEmailConfirmation(code), confirmEmail(code))

        assertEquals(listOf(200, 204, GONE, GONE), responses.map { it.statusCode })
        responses.forEach { assertTrue(it.headers.getValues("Set-Cookie").isEmpty(), it.headers.toString()) }
    }

    @Test
    fun `the same link touched again is no longer valid`() {
        val code = accountWithLink(newEmail())
        confirmEmail(code).then().statusCode(204)

        assertGone(readEmailConfirmation(code))
        assertGone(confirmEmail(code))
    }

    @Test
    fun `a link 7 days and 1 minute after the sending is no longer valid, and the account stays unconfirmed`() {
        val email = newEmail()
        val code = accountWithLink(email)

        clock.advance(Duration.ofDays(7).plusMinutes(1))

        assertGone(readEmailConfirmation(code))
        assertGone(confirmEmail(code))
        assertNull(accounts.emailConfirmedAtOf(email))
    }

    @Test
    fun `the previous link is no longer valid after a newer one, which still works`() {
        val email = newEmail()
        val previous = accountWithLink(email)

        sendConfirmationEmail.execute(newerRequest(), AccountId(UUID.fromString(accounts.accountIdOf(email))))
        val newer = eventually("chegar a mensagem nova") { mailbox.all(email).takeIf { it.size == 2 }?.last()?.code }

        assertGone(readEmailConfirmation(previous))
        assertGone(confirmEmail(previous))
        assertNull(accounts.emailConfirmedAtOf(email))
        confirmEmail(newer).then().statusCode(204)
    }

    @Test
    fun `an invented code, an empty one and a missing one are no longer valid`() {
        accountWithLink(newEmail())

        listOf("codigo-inventado", "", null).forEach {
            assertGone(readEmailConfirmation(it))
            assertGone(confirmEmail(it))
        }
    }

    @Test
    fun `used, expired, replaced and unknown links get the very same answer`() {
        val used = accountWithLink(newEmail()).also { confirmEmail(it).then().statusCode(204) }
        val replacedEmail = newEmail()
        val replaced = accountWithLink(replacedEmail)
        sendConfirmationEmail.execute(newerRequest(), AccountId(UUID.fromString(accounts.accountIdOf(replacedEmail))))
        val expired = accountWithLink(newEmail())
        clock.advance(Duration.ofDays(8))

        val answers = listOf(used, replaced, expired, "codigo-inventado").flatMap {
            listOf(readEmailConfirmation(it), confirmEmail(it))
        }

        answers.forEach { assertGone(it) }
        assertEquals(1, answers.map { it.body.asString() }.toSet().size, "as respostas mudam conforme o caso")
    }

    @Test
    fun `the open session says whether the e-mail is confirmed, before and after`() {
        val email = newEmail()
        val token = createAccount(email = email).cookie(SESSION_COOKIE)
        val code = linkOf(email)

        readSession(token).then().statusCode(200)
            .body("accountEmail", equalTo(email)).body("emailConfirmed", equalTo(false))
        confirmEmail(code).then().statusCode(204)
        readSession(token).then().statusCode(200).body("emailConfirmed", equalTo(true))
        signIn(email).then().statusCode(201).body("emailConfirmed", equalTo(true))
    }

    @Test
    fun `the session of a new account says the e-mail is not confirmed yet`() {
        val email = newEmail()

        createAccount(email = email).then().statusCode(201)
            .body("accountEmail", equalTo(email)).body("emailConfirmed", equalTo(false))
    }

    @Test
    fun `both routes refuse a request without the CSRF protection and confirm nothing`() {
        val email = newEmail()
        val code = accountWithLink(email)

        listOf("/api/v1/email-confirmation/details", "/api/v1/email-confirmation").forEach {
            given().contentType(ContentType.JSON).body(mapOf("code" to code)).post(it)
                .then().statusCode(403).contentType("application/problem+json")
        }

        assertNull(accounts.emailConfirmedAtOf(email))
    }

    @Test
    fun `a body that is not the expected one is refused`() {
        listOf("/api/v1/email-confirmation/details", "/api/v1/email-confirmation").forEach {
            given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body("null").post(it)
                .then().statusCode(400).contentType("application/problem+json")
        }
    }

    /** Cria a conta e devolve o código do link que chegou ao Mailpit, já marcado como enviado. */
    private fun accountWithLink(email: String, name: String = "Ana Souza"): String {
        createAccount(name = name, email = email).then().statusCode(201)
        return linkOf(email)
    }

    private fun linkOf(email: String): String {
        val code = mailbox.first(email).code
        // O Mailpit recebe a mensagem um pouco antes de o worker marcar o envio, quando o prazo começa.
        eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }
        return code
    }

    // Os pedidos do cadastro têm o UUIDv7 do relógio de verdade; este é mais novo que todos eles.
    private fun newerRequest() = requestAt(System.currentTimeMillis() + 60_000)

    private fun assertGone(response: Response) {
        response.then().statusCode(GONE).contentType("application/problem+json")
            .header("Cache-Control", "no-store")
            .body("title", equalTo("Este link não vale mais"))
            .body("detail", equalTo("Se você já confirmou o e-mail, é só entrar."))
    }
}

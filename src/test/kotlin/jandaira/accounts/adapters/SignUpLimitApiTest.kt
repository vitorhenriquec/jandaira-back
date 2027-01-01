package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.createAccount
import jandaira.accounts.createAccountAroundCaddy
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import jandaira.accounts.wholeAnswer
import jandaira.atOnce
import jandaira.events.EventsDatabase
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import kotlin.random.Random

private const val ACCOUNTS = "ACCOUNTS"
private const val USED_EMAILS = "USED_EMAILS"
private const val REFUSED_PASSWORD = "bola#73fim"
private val PROBLEM_FIELDS = setOf("status", "title", "detail", "errors")

/** Os limites de cadastros por rede (AD-27). Cada teste usa a própria rede e só adianta o relógio. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class SignUpLimitApiTest {
    @Inject
    lateinit var database: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    private val school = newNetwork()
    private val home = newNetwork()

    @Test
    fun `E01-REQ-32 a network creates 60 accounts in an hour, and the next one waits only there`() {
        create(60)

        val refused = signUp()

        assertMustWait(ACCOUNTS, 3600, refused)
        refused.then().contentType("application/problem+json").header("Cache-Control", "no-store")
            .body("status", equalTo(429)).body("errors", equalTo(emptyList<Any>()))
        createAccount(address = home).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-32 the hour runs - 10 minutes later one account fits, and the next one waits for the second`() {
        create(1)
        clock.advance(Duration.ofMinutes(20))
        create(59)
        clock.advance(Duration.ofMinutes(30))
        assertMustWait(ACCOUNTS, 600, signUp())

        clock.advance(Duration.ofMinutes(10))

        create(1)
        assertMustWait(ACCOUNTS, 20 * 60, signUp())
    }

    @Test
    fun `E01-REQ-32 after 20 e-mails already used, a new e-mail and a used one get exactly the same answer`() {
        val used = accountElsewhere()
        reuse(used, 20)

        val answers = listOf(newEmail(), used).map { signUp(it) }

        answers.forEach { assertMustWait(USED_EMAILS, 900, it) }
        assertEquals(wholeAnswer(answers.first()), wholeAnswer(answers.last()))
        createAccount(address = home).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-32 with too many accounts too, a new e-mail and a used one get exactly the same answer`() {
        val used = accountElsewhere()
        create(60)

        val answers = listOf(newEmail(), used).map { signUp(it) }

        answers.forEach { assertMustWait(ACCOUNTS, 3600, it) }
        assertEquals(wholeAnswer(answers.first()), wholeAnswer(answers.last()))
    }

    @Test
    fun `E01-REQ-32 a twentieth used e-mail more than 15 minutes after the first does not block`() {
        val used = accountElsewhere()
        reuse(used, 19)
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))
        reuse(used, 1)

        create(1)
    }

    @Test
    fun `E01-REQ-32 insisting during the wait for the accounts does not change its end`() {
        create(60)
        clock.advance(Duration.ofMinutes(10))
        repeat(5) { assertMustWait(ACCOUNTS, 50 * 60, signUp()) }
        clock.advance(Duration.ofMinutes(50).minusMillis(1))
        assertMustWait(ACCOUNTS, 1, signUp())

        clock.advance(Duration.ofMillis(1))

        create(1)
    }

    @Test
    fun `E01-REQ-32 insisting during the wait for the used e-mails does not change its end`() {
        val used = accountElsewhere()
        reuse(used, 20)
        clock.advance(Duration.ofSeconds(350))
        repeat(6) { assertMustWait(USED_EMAILS, 550, signUp(listOf(newEmail(), used)[it % 2])) }
        clock.advance(Duration.ofMillis(549_001))
        assertMustWait(USED_EMAILS, 1, signUp(used))

        clock.advance(Duration.ofMillis(999))

        reuse(used, 1)
        create(1)
    }

    @Test
    fun `E01-REQ-32 a field outside the rule never counts, and is reported even during the wait`() {
        repeat(70) { signUp(password = REFUSED_PASSWORD).then().statusCode(422) }
        create(1)
        reuse(accountElsewhere(), 20)
        assertMustWait(USED_EMAILS, 900, signUp())

        signUp(password = REFUSED_PASSWORD).then().statusCode(422).body("errors.field", equalTo(listOf("password")))
    }

    @Test
    fun `E01-REQ-32 80 sign-ups at the same time create 60 accounts`() {
        val emails = List(80) { newEmail() }

        val statuses = atOnce(80) { signUp(emails[it]).statusCode }

        assertEquals(mapOf(201 to 60, 429 to 20), statuses.groupingBy { it }.eachCount())
        assertEquals(60, emails.sumOf { database.countAccountsWith(it) })
    }

    @Test
    fun `E01-REQ-32 40 used e-mails at the same time learn 20 answers`() {
        val emails = List(40) { accountElsewhere() }

        val statuses = atOnce(40) { signUp(emails[it]).statusCode }

        assertEquals(mapOf(409 to 20, 429 to 20), statuses.groupingBy { it }.eachCount())
    }

    @Test
    fun `E01-REQ-32 the refusal creates nothing, and the account open in this browser stays open`() {
        val open = createAccount(address = home).cookie(SESSION_COOKIE)
        reuse(accountElsewhere(), 20)
        val before = everythingCreated()

        val refused = createAccount(token = open, address = school)

        assertMustWait(USED_EMAILS, 900, refused)
        assertFalse(refused.headers.hasHeaderWithName("Set-Cookie"))
        assertEquals(before, everythingCreated())
        readSession(open).then().statusCode(200)
    }

    @Test
    fun `E01-REQ-32 while the network waits to sign up, who has an account signs in`() {
        val ana = accountElsewhere()
        reuse(ana, 20)
        assertMustWait(USED_EMAILS, 900, signUp())

        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `AD-27 addresses of the same IPv6 prefix are one network`() {
        val used = accountElsewhere()
        val prefix = "2001:db8:${HexFormat.of().toHexDigits(Random.nextInt().toShort())}"
        repeat(20) { createAccount(email = used, address = "$prefix:1::$it").then().statusCode(409) }

        assertMustWait(USED_EMAILS, 900, createAccount(address = "$prefix:1:ffff::9"))
        createAccount(address = "$prefix:2::1").then().statusCode(201)
    }

    @Test
    fun `AD-27 an invented X-Forwarded-For is ignored when it does not come from Caddy`() {
        val used = accountElsewhere()
        repeat(20) { assertEquals(409, createAccountAroundCaddy(used, newNetwork()).statusCode()) }

        assertEquals(429, createAccountAroundCaddy(newEmail(), school).statusCode())

        create(1)
    }

    /** Nada da contagem fica na memória da API: com as 60 já no banco, como depois de reiniciar, a espera continua. */
    @Test
    fun `AD-27 the count is the one in the database`() {
        val network = HexFormat.of().formatHex(hmac.of(ClientNetwork(InetAddress.ofLiteral(school).address)))
        val countedAt = clock.instant().minus(Duration.ofMinutes(50))
        database.executeAsTheApi(
            """
            INSERT INTO accounts.counted_sign_ups (network_hmac, outcome, counted_at)
            SELECT '\x$network'::bytea, 'CREATED', '$countedAt' FROM generate_series(1, 60)
            """,
        )

        assertMustWait(ACCOUNTS, 600, signUp())
    }

    @Test
    fun `AD-27 the database keeps neither the e-mail nor the address, nor a digest without the key`() {
        val email = newEmail()
        val before = database.countedSignUps().toSet()
        signUp(email).then().statusCode(201)
        signUp(email).then().statusCode(409)

        val rows = database.countedSignUps().filter { it !in before }

        assertEquals(2, rows.size)
        val sha256 = MessageDigest.getInstance("SHA-256")
        val readable = listOf(email.toByteArray(), school.toByteArray(), InetAddress.ofLiteral(school).address)
        val digests = (readable + readable.map(sha256::digest)).map(HexFormat.of()::formatHex)
        rows.forEach { row -> (digests + email + school).forEach { assertFalse(row.contains(it), row) } }
        assertEquals(setOf("id", "network_hmac", "outcome", "counted_at"), database.columnsOf("counted_sign_ups"))
    }

    @Test
    fun `AD-13 the contract describes the refusal, how long to wait and which limit refused`() {
        val refusal = "paths.'/api/v1/accounts'.post.responses.'429'"
        val schemas = "components.schemas"
        given().accept("application/json").get("/q/openapi").then().statusCode(200)
            .body("$refusal.headers.'Retry-After'.schema.type", equalTo("integer"))
            .body("$refusal.headers.'Retry-After'.required", equalTo(true))
            .body(
                "$refusal.content.'application/problem+json'.schema.'\$ref'",
                equalTo("#/components/schemas/TooManySignUpsProblem"),
            )
            .body("$schemas.SignUpLimit.enum", equalTo(listOf(ACCOUNTS, USED_EMAILS)))
            .body("$schemas.TooManySignUpsProblem.required.toSet()", equalTo(PROBLEM_FIELDS + "limit"))
            .body("paths.'/api/v1/accounts'.post.parameters.name", equalTo(listOf("X-Jandaira-Request")))
    }

    private fun signUp(email: String = newEmail(), password: String = VALID_PASSWORD) =
        createAccount(email = email, password = password, address = school)

    /** Cria contas na escola, cada uma com o seu e-mail. */
    private fun create(count: Int) = repeat(count) { signUp().then().statusCode(201) }

    /** Repete na escola o cadastro de um e-mail que já tem conta. */
    private fun reuse(email: String, times: Int) = repeat(times) { signUp(email).then().statusCode(409) }

    /** Uma conta criada em outra rede, para não contar na escola. */
    private fun accountElsewhere() = newEmail().also { createAccount(email = it).then().statusCode(201) }

    private fun everythingCreated() = listOf(
        database.countAccounts(), database.countSessions(), events.countEvents(), database.confirmationRequests().size,
        database.countedSignUps().size,
    )

    private fun assertMustWait(limit: String, seconds: Int, response: Response) {
        response.then().statusCode(429).header("Retry-After", seconds.toString()).body("limit", equalTo(limit))
    }
}

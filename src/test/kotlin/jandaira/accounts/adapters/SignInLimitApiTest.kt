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
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import jandaira.accounts.signInAroundCaddy
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private const val WRONG_PASSWORD = "Bola#73fin"

/** Cada teste usa a própria rede e só adianta o relógio. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class SignInLimitApiTest {
    @Inject
    lateinit var database: AccountsDatabase

    @Inject
    lateinit var clock: ManualClock

    private val school = newNetwork()
    private val home = newNetwork()

    @Test
    fun `five wrong passwords are refused as before, and the sixth attempt must wait even with the right one`() {
        val ana = newAccount()
        val open = signIn(ana, address = school).cookie(SESSION_COOKIE)
        val before = database.countSessions()

        fail(ana, 5)
        val blocked = signIn(ana, token = open, address = school)

        blocked.then().statusCode(429).contentType("application/problem+json")
            .header("Retry-After", "900").header("Cache-Control", "no-store")
            .body("status", equalTo(429)).body("errors", equalTo(emptyList<Any>()))
        assertFalse(blocked.headers.hasHeaderWithName("Set-Cookie"))
        assertEquals(before, database.countSessions())
        readSession(open).then().statusCode(200)
    }

    @Test
    fun `insisting does not change the end of the wait, which is rounded up to a whole second`() {
        val ana = newAccount()
        fail(ana, 5)
        clock.advance(Duration.ofSeconds(350))
        repeat(7) { assertMustWait(550, signIn(ana, listOf(VALID_PASSWORD, WRONG_PASSWORD)[it % 2], address = school)) }

        clock.advance(Duration.ofMillis(549_001))
        assertMustWait(1, signIn(ana, address = school))

        clock.advance(Duration.ofMillis(999))
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `a fifth failure more than 15 minutes after the first does not block`() {
        val ana = newAccount()
        fail(ana, 4)
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))
        fail(ana, 1)
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `while Ana waits, Bia signs in from the same network and Ana from another`() {
        val ana = newAccount()
        val bia = newAccount()
        fail(ana, 5)
        signIn(bia, address = school).then().statusCode(201)
        assertMustWait(900, signIn(ana, address = school))

        signIn(ana, address = home).then().statusCode(201)

        // Entrar zera a contagem do e-mail em todas as redes: a espera na escola também acaba.
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `capitals and spaces around the e-mail count together`() {
        val ana = newAccount()
        fail(ana, 2)
        fail("${ana.uppercase()} ", 3)
        assertMustWait(900, signIn(ana, address = school))
    }

    @Test
    fun `an e-mail without an account, or malformed, gets exactly the same answer`() {
        val blocked = listOf(newAccount(), newEmail(), "ana@exemplo", "").map { email ->
            fail(email, 5)
            signIn(email, address = school).also { assertMustWait(900, it) }
        }
        blocked.forEach { assertEquals(wholeAnswer(blocked.first()), wholeAnswer(it)) }
    }

    @Test
    fun `signing in starts the count of the e-mail again`() {
        val ana = newAccount()
        fail(ana, 4)
        signIn(ana, address = school).then().statusCode(201)
        fail(ana, 4)
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `100 failures block the whole network with the same answer, and only that network`() {
        val ana = newAccount()
        val blockedAlone = newNetwork().let { alone ->
            repeat(5) { signIn(ana, WRONG_PASSWORD, address = alone).then().statusCode(401) }
            signIn(ana, address = alone)
        }
        atOnce(99) { signIn(newEmail(), address = school) }.forEach { it.then().statusCode(401) }
        // Entrar não zera a contagem da rede.
        signIn(ana, address = school).then().statusCode(201)
        fail(newEmail(), 1)

        val blocked = signIn(ana, address = school)

        assertMustWait(900, blocked)
        assertEquals(wholeAnswer(blockedAlone), wholeAnswer(blocked))
        signIn(ana, address = home).then().statusCode(201)
        clock.advance(Duration.ofMinutes(15))
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `a failure keeps counting for the network after the person signs in`() {
        val ana = newAccount()
        fail(ana, 4)
        signIn(ana, address = school).then().statusCode(201)
        atOnce(96) { signIn(newEmail(), address = school) }.forEach { it.then().statusCode(401) }
        assertMustWait(900, signIn(ana, address = school))
    }

    @Test
    fun `120 people of the same school sign in`() {
        val people = atOnce(120) { newAccount() }
        atOnce(120) { signIn(people[it], address = school) }.forEach { it.then().statusCode(201) }
    }

    @Test
    fun `20 wrong passwords at the same time learn at most 5 answers`() {
        val ana = newAccount()
        val statuses = atOnce(20) { signIn(ana, WRONG_PASSWORD, address = school).statusCode }
        assertEquals(mapOf(401 to 5, 429 to 15), statuses.groupingBy { it }.eachCount())
    }

    @Test
    fun `120 wrong passwords at the same time, each with its e-mail, learn at most 100 answers`() {
        val statuses = atOnce(120) { signIn(newEmail(), WRONG_PASSWORD, address = school).statusCode }
        assertEquals(mapOf(401 to 100, 429 to 20), statuses.groupingBy { it }.eachCount())
    }

    @Test
    fun `an invented X-Forwarded-For is ignored when it does not come from Caddy`() {
        val ana = newAccount()
        repeat(5) { assertEquals(401, signInAroundCaddy(ana, WRONG_PASSWORD, newNetwork()).statusCode()) }
        assertEquals(429, signInAroundCaddy(ana, VALID_PASSWORD, newNetwork()).statusCode())
        signIn(ana, address = school).then().statusCode(201)
    }

    @Test
    fun `addresses of the same IPv6 prefix are one network`() {
        val ana = newAccount()
        val prefix = "2001:db8:${HexFormat.of().toHexDigits(ana.hashCode().toShort())}"
        repeat(5) { signIn(ana, WRONG_PASSWORD, address = "$prefix:1::$it").then().statusCode(401) }
        assertMustWait(900, signIn(ana, address = "$prefix:1:ffff::9"))
        signIn(ana, address = "$prefix:2::1").then().statusCode(201)
    }

    @Test
    fun `the database keeps neither the e-mail nor the address, nor a digest without the key`() {
        val ana = newAccount()
        val before = database.failedSignIns().toSet()
        fail(ana, 1)

        val row = database.failedSignIns().single { it !in before }

        val sha256 = MessageDigest.getInstance("SHA-256")
        val address = InetAddress.ofLiteral(school).address
        val readable = listOf(ana.toByteArray(), school.toByteArray(), address)
        (readable + readable.map(sha256::digest)).forEach { assertFalse(row.contains(HexFormat.of().formatHex(it)), row) }
        listOf(ana, school).forEach { assertFalse(row.contains(it), row) }
        assertEquals(setOf("id", "network_hmac", "email_hmac", "failed_at"), database.columnsOf("failed_sign_ins"))
        assertEquals(2, Regex("[0-9a-f]{64}").findAll(row).map { it.value }.toSet().size, row)
    }

    @Test
    fun `the contract describes the refusal and how long to wait`() {
        val refusal = "paths.'/api/v1/session'.post.responses.'429'"
        given().accept("application/json").get("/q/openapi").then().statusCode(200)
            .body("$refusal.content.'application/problem+json'", notNullValue())
            .body("$refusal.headers.'Retry-After'.schema.type", equalTo("integer"))
            .body("$refusal.headers.'Retry-After'.required", equalTo(true))
            .body("paths.'/api/v1/session'.post.parameters.name", equalTo(listOf("X-Jandaira-Request")))
    }

    private fun newAccount() = newEmail().also { createAccount(email = it).then().statusCode(201) }

    private fun fail(email: String, times: Int) =
        repeat(times) { signIn(email, WRONG_PASSWORD, address = school).then().statusCode(401) }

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

    private fun wholeAnswer(response: Response) = listOf(
        response.statusLine,
        response.headers.filter { it.name != "Date" }.map { "${it.name}: ${it.value}" },
        response.body.asString(),
    )
}

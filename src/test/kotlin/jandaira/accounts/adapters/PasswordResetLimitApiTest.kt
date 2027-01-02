package jandaira.accounts.adapters

import io.quarkus.narayana.jta.QuarkusTransaction
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.PASSWORD_RESET_COOKIE
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.application.ConcludePasswordChange
import jandaira.accounts.application.PasswordChange
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.application.ResetCodes
import jandaira.accounts.application.ResetPermissions
import jandaira.accounts.application.SCHOOL_NETWORK
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.requestConfirmationEmail
import jandaira.accounts.requestPasswordResetCode
import jandaira.accounts.requestPasswordResetCodeAroundCaddy
import jandaira.accounts.signIn
import jandaira.accounts.wholeAnswer
import jandaira.atOnce
import jandaira.events.EventsDatabase
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.nullValue
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val NEW_PASSWORD = "Nuvem#82kt"
private const val CODE = "482913"

/** Os 5 erros no código e os limites de pedidos (AD-31), com o worker e o Mailpit de verdade. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PasswordResetLimitApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    @Inject
    lateinit var requests: PasswordResetRequests

    @Inject
    lateinit var codes: ResetCodes

    @Inject
    lateinit var permissions: ResetPermissions

    @Inject
    lateinit var concludePasswordChange: ConcludePasswordChange

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }
    private val school = newNetwork()
    private val home = newNetwork()

    @Test
    fun `E01-REQ-40 five errors count down and end the code, and the right one is refused after them`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)

        assertEquals(listOf("422 4", "422 3", "422 2", "422 1", "410"), List(5) { summaryOf(fail(email)) })

        assertRefused(checkPasswordResetCode(email, code))
        signIn(email, VALID_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-40 the wrong code says how many attempts are left, and the fifth error is the code that is gone`() {
        val email = newEmail()
        requestPasswordResetCode(email).then().statusCode(202)

        fail(email).then().contentType("application/problem+json").header("Cache-Control", "no-store")
            .body("title", equalTo("Código inválido")).body("remainingAttempts", equalTo(4))
            .body("errors", equalTo(emptyList<Any>()))
        repeat(3) { fail(email) }
        val fifth = fail(email)

        fifth.then().statusCode(410).body("remainingAttempts", nullValue())
        assertEquals(wholeAnswer(checkPasswordResetCode(newEmail(), CODE)), wholeAnswer(fifth))
    }

    @Test
    fun `E01-REQ-40 after 4 errors the right code still gives the permission`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        repeat(4) { fail(email).then().statusCode(422) }

        checkPasswordResetCode(email, code).then().statusCode(204)
    }

    @Test
    fun `E01-REQ-40 a new code starts the count again, and the one with 5 errors stays refused`() {
        val email = newAccountEmail()
        val previous = steps.requestAndReceiveCode(email)
        repeat(5) { fail(email) }
        clock.advance(Duration.ofMinutes(1))
        val newer = steps.requestAndReceiveCode(email, count = 2)

        assertEquals("422 4", summaryOf(fail(email)))

        if (previous != newer) assertRefused(checkPasswordResetCode(email, previous))
        checkPasswordResetCode(email, newer).then().statusCode(204)
    }

    @Test
    fun `E01-REQ-40 malformed, expired, used and replaced codes do not count`() {
        val email = newAccountEmail()
        val replaced = steps.requestAndReceiveCode(email)
        clock.advance(Duration.ofMinutes(1))
        val used = steps.requestAndReceiveCode(email, count = 2)
        if (replaced != used) assertRefused(checkPasswordResetCode(email, replaced))
        val permission = steps.permissionOf(checkPasswordResetCode(email, used))
        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)
        assertRefused(checkPasswordResetCode(email, used))
        clock.advance(Duration.ofMinutes(1))
        val expired = steps.requestAndReceiveCode(email, count = 3)
        clock.advance(Duration.ofMinutes(16))
        assertRefused(checkPasswordResetCode(email, expired))
        listOf("", "4829", "4829131").forEach { checkPasswordResetCode(email, it).then().statusCode(400) }

        assertEquals("422 4", summaryOf(fail(email)))
    }

    @Test
    fun `E01-REQ-40 a malformed code gets the same answer with and without an account`() {
        val known = newAccountEmail()
        requestPasswordResetCode(known).then().statusCode(202)

        val answers = listOf(known, newEmail()).flatMap { email ->
            listOf("", "4829", "4829131", null).map { checkPasswordResetCode(email, it) }
        }

        answers.first().then().statusCode(400).contentType("application/problem+json")
        assertEquals(1, answers.map(::wholeAnswer).toSet().size)
        assertEquals(0, steps.requestsOf(known).single().failedAttempts)
    }

    @Test
    fun `E01-REQ-40 five errors on another device do not take back the permission already given`() {
        val email = newAccountEmail()
        val permission = steps.permissionFor(email)
        repeat(5) { fail(email) }

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)

        signIn(email, NEW_PASSWORD).then().statusCode(201)
    }

    @Test
    fun `E01-REQ-40 20 wrong codes at the same time learn 4 answers, and the right one never passes, 20 times`() {
        val emails = List(20) { newAccountEmail() }
        emails.forEach { requestPasswordResetCode(it).then().statusCode(202) }

        emails.forEach { email ->
            val code = steps.receiveCode(email)
            val answers = atOnce(20) { summaryOf(fail(email)) }

            assertEquals(List(16) { "410" } + listOf("422 1", "422 2", "422 3", "422 4"), answers.sorted())
            assertRefused(checkPasswordResetCode(email, code))
        }
    }

    @Test
    fun `codes checked while the worker marks the sending never deadlock, and no error is lost`() = repeat(30) {
        val email = newEmail()
        val older = sentRequest(email, "111111")
        val newer = requests.add(email, SCHOOL_NETWORK, null, clock.instant())
        val newerHash = codes.hash(email, ResetCode(CODE))
        requests.prepare(newer, newerHash)

        val answers = atOnce(5) {
            if (it == 0) "".also { requests.markSent(newer, newerHash, clock.instant()) } else summaryOf(fail(email))
        }

        assertEquals(listOf("", "422 1", "422 2", "422 3", "422 4"), answers.sorted())
        val (first, second) = steps.requestsOf(email)
        assertEquals(older to newer, first.id to second.id)
        assertNotNull(first.replacedAt)
        assertEquals(clock.instant(), second.sentAt)
        assertEquals(4, second.failedAttempts)
        checkPasswordResetCode(email, CODE).then().statusCode(204)
    }

    @Test
    fun `codes checked while the password changes never deadlock, and no error is lost`() = repeat(30) {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val account = AccountId(UUID.fromString(accounts.accountIdOf(email)))
        val used = sentRequest(email, CODE)
        val permission = permissions.hash(permissions.generate())
        requests.grantPermission(used, permission, clock.instant() + Duration.ofMinutes(15))
        requests.add(email, SCHOOL_NETWORK, account, clock.instant())

        val answers = atOnce(5) {
            if (it > 0) return@atOnce summaryOf(fail(email))
            concludePasswordChange.execute(permission, account, PasswordHash("x")).also { change ->
                assertEquals(PasswordChange.Changed, change)
            }
            ""
        }

        assertEquals(listOf("", "422 1", "422 2", "422 3", "422 4"), answers.sorted())
        val (first, second) = steps.requestsOf(email)
        assertNotNull(first.usedAt)
        assertNotNull(second.replacedAt)
        assertEquals(4, second.failedAttempts)
    }

    @Test
    fun `marking the sending and the use waits for the code being checked for the same e-mail`() {
        val email = newEmail()
        val request = requests.add(email, SCHOOL_NETWORK, null, clock.instant())
        val hash = codes.hash(email, ResetCode(CODE))
        requests.prepare(request, hash)
        val permission = permissions.hash(permissions.generate())
        requests.grantPermission(request, permission, clock.instant() + Duration.ofMinutes(15))

        assertWaitsForTheLockOf(email) { requests.markSent(request, hash, clock.instant()) }
        assertNotNull(steps.requestsOf(email).single().sentAt)
        assertWaitsForTheLockOf(email) { requests.markUsed(permission, clock.instant()) }
        assertNotNull(steps.requestsOf(email).single().usedAt)
    }

    @Test
    fun `E01-REQ-41 the same sequence gets the same answers with and without an account, with the worker on`() {
        val known = newAccountEmail()

        val withAccount = PasswordResetSequence(clock).run(known) { steps.receiveCode(known, it) }
        val withoutAccount = PasswordResetSequence(clock).run(newEmail())

        assertEquals(PasswordResetSequence.EXPECTED, withAccount.map(::summaryOf))
        assertEquals(withAccount.map(::wholeAnswer), withoutAccount.map(::wholeAnswer))
    }

    @Test
    fun `E01-REQ-42 another request 20 seconds later is refused, with nothing recorded, and the code stays as it was`() {
        val email = newAccountEmail()
        val code = steps.requestAndReceiveCode(email)
        fail(email).then().statusCode(422)
        clock.advance(Duration.ofSeconds(20))

        val refused = requestPasswordResetCode(email)

        refused.then().statusCode(429).contentType("application/problem+json").header("Cache-Control", "no-store")
            .header("Retry-After", "40").body("limit", equalTo("MINUTE")).body("errors", equalTo(emptyList<Any>()))
        val request = steps.requestsOf(email).single()
        assertEquals(1, request.failedAttempts)
        assertNull(request.replacedAt)
        assertEquals(1, events.eventsAbout(request.id).size)
        assertEquals(1, mailbox.resetMessages(email).size)
        checkPasswordResetCode(email, code).then().statusCode(204)
    }

    @Test
    fun `E01-REQ-42 insisting during the wait does not make it longer`() {
        val email = newEmail()
        accept(email)
        repeat(5) { assertMustWait("MINUTE", 60, requestPasswordResetCode(email)) }
        clock.advance(Duration.ofMillis(59_001))
        assertMustWait("MINUTE", 1, requestPasswordResetCode(email))

        clock.advance(Duration.ofMillis(999))
        accept(email)
    }

    @Test
    fun `E01-REQ-42 the sixth request in an hour waits for the hour, with and without an account`() {
        val emails = listOf(newAccountEmail(), newEmail())
        repeat(5) {
            emails.forEach { accept(it) }
            clock.advance(Duration.ofMinutes(2))
        }

        val refusals = emails.map { requestPasswordResetCode(it) }

        refusals.forEach { assertMustWait("EMAIL", 50 * 60, it) }
        assertEquals(wholeAnswer(refusals.first()), wholeAnswer(refusals.last()))
        clock.advance(Duration.ofMinutes(50))
        accept(emails.last())
    }

    @Test
    fun `E01-REQ-42 the eleventh request in a day waits for the day`() {
        val email = newEmail()
        repeat(10) {
            accept(email)
            clock.advance(Duration.ofMinutes(15))
        }

        assertMustWait("EMAIL", 24 * 3600 - 150 * 60, requestPasswordResetCode(email))
    }

    @Test
    fun `E01-REQ-42 60 requests in an hour refuse the next one of the network, and only there`() {
        repeat(60) { accept(newEmail(), school) }
        val email = newEmail()

        assertMustWait("NETWORK", 3600, requestPasswordResetCode(email, school))

        accept(email, home)
        clock.advance(Duration.ofHours(1))
        accept(newEmail(), school)
    }

    @Test
    fun `E01-REQ-42 10 requests at the same time for one e-mail accept 1`() {
        val email = newEmail()

        val statuses = atOnce(10) { requestPasswordResetCode(email).statusCode }

        assertEquals(mapOf(202 to 1, 429 to 9), statuses.groupingBy { it }.eachCount())
        assertEquals(1, steps.requestsOf(email).size)
    }

    @Test
    fun `E01-REQ-42 80 requests at the same time in one network, each with its e-mail, accept 60`() {
        val statuses = atOnce(80) { requestPasswordResetCode(newEmail(), school).statusCode }

        assertEquals(mapOf(202 to 60, 429 to 20), statuses.groupingBy { it }.eachCount())
    }

    @Test
    fun `E01-REQ-42 capitals and spaces around the e-mail count together`() {
        val email = newEmail()
        accept(email)

        assertMustWait("MINUTE", 60, requestPasswordResetCode("${email.uppercase()} "))
    }

    @Test
    fun `E01-REQ-42 addresses of the same IPv6 prefix are one network, and an invented address is ignored`() {
        val emails = List(4) { newEmail() }
        accept(emails[0], "2001:db8:25:1::1")
        accept(emails[1], "2001:db8:25:1:ffff::9")
        accept(emails[2], "2001:db8:25:2::1")
        assertEquals(202, requestPasswordResetCodeAroundCaddy(emails[3], school).statusCode())

        val (first, samePrefix, otherPrefix, aroundCaddy) = emails.map { steps.requestsOf(it).single().networkHmac }

        assertArrayEquals(first, samePrefix)
        assertFalse(first.contentEquals(otherPrefix))
        assertArrayEquals(hmac.of(ClientNetwork(InetAddress.ofLiteral("127.0.0.2").address)), aroundCaddy)
    }

    @Test
    fun `E01-REQ-42 the message of confirmation is counted apart`() {
        val email = newEmail()
        val session = createAccount(email = email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        clock.advance(Duration.ofMinutes(1))
        requestConfirmationEmail(session).then().statusCode(202)
        clock.advance(Duration.ofSeconds(10))

        accept(email)
    }

    @Test
    fun `AD-27 the counts live in the database, with neither the e-mail nor the address readable`() {
        val email = newEmail()
        val before = accounts.passwordResetRequests().toSet()
        accept(email, school)
        repeat(3) { fail(email) }

        val row = accounts.passwordResetRequests().single { it !in before }

        val address = InetAddress.ofLiteral(school).address
        val readable = listOf(email.toByteArray(), school.toByteArray(), address).map(HexFormat.of()::formatHex)
        (readable + email + school).forEach { assertFalse(row.contains(it), row) }
        assertEquals(3, steps.requestsOf(email).single().failedAttempts)
        assertArrayEquals(hmac.of(ClientNetwork(address)), steps.requestsOf(email).single().networkHmac)
    }

    @Test
    fun `AD-13 the contract describes the wait, the limit and the attempts left`() {
        val root = "paths.'/api/v1/password-reset"
        val schemas = "components.schemas"
        val limited = "$root/requests'.post.responses.'429'"
        val reference = "content.'application/problem+json'.schema.'\$ref'"
        given().accept("application/json").get("/q/openapi").then().statusCode(200)
            .body("$limited.headers.'Retry-After'.schema.type", equalTo("integer"))
            .body("$limited.headers.'Retry-After'.required", equalTo(true))
            .body("$limited.$reference", equalTo("#/components/schemas/TooManyResetCodesProblem"))
            .body("$root/code'.post.responses.'422'.$reference", equalTo("#/components/schemas/WrongResetCodeProblem"))
            .body("$schemas.ResetCodeLimit.enum", equalTo(listOf("MINUTE", "EMAIL", "NETWORK")))
            .body("$schemas.WrongResetCodeProblem.properties.remainingAttempts.type", equalTo("integer"))
            .body("$schemas.WrongResetCodeProblem.required.toSet()", equalTo(PROBLEM_FIELDS + "remainingAttempts"))
            .body("$schemas.TooManyResetCodesProblem.required.toSet()", equalTo(PROBLEM_FIELDS + "limit"))
            .body("$schemas.Problem.properties.keySet()", equalTo(PROBLEM_FIELDS))
    }

    private fun newAccountEmail(): String = newEmail().also { createAccount(email = it).then().statusCode(201) }

    /** Um pedido já enviado com [code], sem evento na outbox: o worker não o toca. */
    private fun sentRequest(email: String, code: String): UUID {
        val request = requests.add(email, SCHOOL_NETWORK, null, clock.instant())
        val hash = codes.hash(email, ResetCode(code))
        requests.prepare(request, hash)
        requests.markSent(request, hash, clock.instant())
        return request
    }

    /** Segura a trava do e-mail, como uma conferência em andamento, e confere que [action] só termina depois dela. */
    private fun assertWaitsForTheLockOf(email: String, action: () -> Unit) {
        val waiting = QuarkusTransaction.requiringNew().call {
            requests.lockUntilCommit(email)
            CompletableFuture.runAsync(action).also {
                assertThrows(TimeoutException::class.java) { it.get(500, TimeUnit.MILLISECONDS) }
            }
        }
        waiting.get(10, TimeUnit.SECONDS)
    }

    private fun fail(email: String) = checkPasswordResetCode(email, NEVER_THE_CODE)

    private fun accept(email: String, address: String = newNetwork()) =
        requestPasswordResetCode(email, address).then().statusCode(202)

    private fun assertMustWait(limit: String, seconds: Int, response: Response) =
        assertEquals("429 $limit $seconds", summaryOf(response))

    private fun assertRefused(response: Response) {
        response.then().statusCode(410)
        assertNull(response.cookie(PASSWORD_RESET_COOKIE))
    }

    private fun summaryOf(response: Response) = PasswordResetSequence.summaryOf(response)

    private companion object {
        val PROBLEM_FIELDS = setOf("status", "title", "detail", "errors")
    }
}

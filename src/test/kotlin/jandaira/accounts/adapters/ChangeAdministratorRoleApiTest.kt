package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.application.AccountRoleResult
import jandaira.accounts.application.ConcludeRoleChange
import jandaira.accounts.changeRole
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.RequestedRole
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.WrittenValue
import jandaira.accounts.listAccounts
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readAccountRole
import jandaira.accounts.readSession
import jandaira.accounts.sendRoleChange
import jandaira.accounts.signIn
import jandaira.events.EventsDatabase
import jandaira.eventually
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

private const val REVIEWER = "REVIEWER"
private const val ADMINISTRATOR = "ADMINISTRATOR"
private const val WRONG_PASSWORD = "Bola#73fin"

/** Dar e retirar o papel de Administrador, com a senha de quem pede. Cada teste usa a própria rede. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ChangeAdministratorRoleApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var concludeRoleChange: ConcludeRoleChange

    private val school = newNetwork()
    private val administratorEmail = newEmail()
    private val administrator by lazy { createAdministrator(accounts, administratorEmail) }
    private val email = newEmail()
    private val account by lazy { accounts.insertAccount("Élisa Nunes", email, emailConfirmedAt = clock.instant()) }

    @Test
    fun `E01-REQ-35 a reviewer becomes administrator and then reviewer again, with one line for each change`() {
        val reviewer = changed(changeRole(administrator, account, REVIEWER, null))

        val given = change(account, ADMINISTRATOR, reviewer)
        given.then().statusCode(200).body("role", equalTo(ADMINISTRATOR)).body("onlyAdministrator", equalTo(false))
        val swapped = change(account, REVIEWER, changed(given))
        swapped.then().statusCode(200).body("role", equalTo(REVIEWER))
        val again = changed(change(account, ADMINISTRATOR, changed(swapped)))
        change(account, null, again).then().statusCode(200).body("role", nullValue())

        val history = accounts.roleHistoryOf(email)
        val expected = listOf(
            null to REVIEWER, REVIEWER to ADMINISTRATOR, ADMINISTRATOR to REVIEWER, REVIEWER to ADMINISTRATOR,
            ADMINISTRATOR to null,
        )
        assertEquals(expected, history.map { it.roleBefore to it.roleAfter })
        assertEquals(setOf(accounts.accountIdOf(administratorEmail)), history.map { it.changedBy }.toSet())
        assertEquals(listOf(1, 1, 1, 1, 0), history.map { events.eventsAbout(UUID.fromString(it.id)).size })
    }

    @Test
    fun `E01-REQ-25 the open session of who gains and loses the role sees each change on the next request`() {
        val person = newEmail()
        val session = createConfirmedAccount(accounts, person)
        val id = accounts.accountIdOf(person)
        listAccounts(session).then().statusCode(404)

        val given = changed(change(id, ADMINISTRATOR, null))
        listAccounts(session).then().statusCode(200)
        readSession(session).then().body("administrator", equalTo(true))

        changed(change(id, null, given))
        listAccounts(session).then().statusCode(404)
        readSession(session).then().statusCode(200).body("administrator", equalTo(false))
    }

    @Test
    fun `E01-REQ-28 reads an administrator, and says when no one else has the role`() {
        administrator
        accounts.keepOnlyAdministrators(administratorEmail)
        val own = accounts.accountIdOf(administratorEmail)
        readAccountRole(administrator, own).then().statusCode(200)
            .body("role", equalTo(ADMINISTRATOR)).body("onlyAdministrator", equalTo(true))

        changed(change(account, ADMINISTRATOR, null))

        listOf(own, account).forEach {
            readAccountRole(administrator, it).then().statusCode(200).body("onlyAdministrator", equalTo(false))
        }
    }

    @Test
    fun `without the password, or with a wrong one, nothing changes and the session stays open`() {
        val other = newEmail()
        val otherId = accounts.insertAccount("Rita", other, ADMINISTRATOR, clock.instant())
        val requests = listOf(account to ADMINISTRATOR, otherId to null, otherId to REVIEWER)

        assertNothingChanges(email, other) {
            requests.forEach { (id, role) ->
                assertRefused(change(id, role, null, null), "password", "REQUIRED")
                assertRefused(change(id, role, null, ""), "password", "REQUIRED")
                val written = """{"role":${role?.let { "\"$it\"" }},"lastRoleChange":null,"password":null}"""
                assertRefused(sendRoleChange(administrator, id, written, school), "password", "REQUIRED")
                assertRefused(change(id, role, null, WRONG_PASSWORD), "password", "WRONG")
            }
        }
        readSession(administrator).then().statusCode(200).body("administrator", equalTo(true))
        // Só os 3 erros contam: com as 9 tentativas sem senha, estes dois já estariam na espera.
        repeat(2) { assertRefused(change(account, ADMINISTRATOR, null, WRONG_PASSWORD), "password", "WRONG") }
        assertMustWait(900, change(account, ADMINISTRATOR, null))
    }

    @Test
    fun `the failures of signing in and of this screen are one count, and both must wait`() {
        administrator
        repeat(3) { signIn(administratorEmail, WRONG_PASSWORD, address = school).then().statusCode(401) }
        repeat(2) { assertRefused(change(account, ADMINISTRATOR, null, WRONG_PASSWORD), "password", "WRONG") }
        clock.advance(Duration.ofSeconds(350))

        assertNothingChanges(email) { assertMustWait(550, change(account, ADMINISTRATOR, null)) }
        signIn(administratorEmail, address = school).then().statusCode(429).header("Retry-After", "550")

        readSession(administrator).then().statusCode(200).body("administrator", equalTo(true))
        assertRefused(change(account, ADMINISTRATOR, null, null), "password", "REQUIRED")
        // O papel de Revisor não pede senha, então não espera.
        val given = changed(changeRole(administrator, account, REVIEWER, null, WRONG_PASSWORD, school))
        changed(changeRole(administrator, account, null, given, address = school))
        clock.advance(Duration.ofSeconds(550))
        change(account, ADMINISTRATOR, accounts.roleHistoryOf(email).last().id).then().statusCode(200)
    }

    @Test
    fun `100 failures in the network also make this screen wait`() {
        administrator
        atTheSameTime(100) { signIn(newEmail(), WRONG_PASSWORD, address = school) }.forEach { it.then().statusCode(401) }

        assertMustWait(900, change(account, ADMINISTRATOR, null))

        changeRole(administrator, account, ADMINISTRATOR, null, VALID_PASSWORD, newNetwork()).then().statusCode(200)
    }

    @Test
    fun `20 wrong passwords at the same time learn at most 5 answers`() {
        administrator
        account

        val statuses = atTheSameTime(20) { change(account, ADMINISTRATOR, null, WRONG_PASSWORD) }.map { it.statusCode }

        assertEquals(mapOf(422 to 5, 429 to 15), statuses.groupingBy { it }.eachCount())
        assertNull(accounts.roleOf(email))
    }

    @Test
    fun `the right password starts the count again, even when the change is refused`() {
        val unconfirmed = newEmail()
        val id = accounts.insertAccount("Davi Rocha", unconfirmed)
        repeat(4) { assertRefused(change(account, ADMINISTRATOR, null, WRONG_PASSWORD), "password", "WRONG") }

        assertNothingChanges(unconfirmed) {
            change(id, ADMINISTRATOR, null).then().statusCode(422).body("errors", hasSize<Any>(0))
        }

        repeat(4) { assertRefused(change(account, ADMINISTRATOR, null, WRONG_PASSWORD), "password", "WRONG") }
        change(account, ADMINISTRATOR, null).then().statusCode(200)
    }

    @Test
    fun `E01-REQ-28 the only administrator does not lose the role, not even when it became the only one just now`() {
        val other = newEmail()
        createAdministrator(accounts, other)
        administrator
        accounts.keepOnlyAdministrators(administratorEmail, other)
        val own = accounts.accountIdOf(administratorEmail)
        readAccountRole(administrator, own).then().body("onlyAdministrator", equalTo(false))
        changed(change(accounts.accountIdOf(other), null, null))

        accounts.executeAsTheApi("UPDATE accounts.accounts SET email_confirmed_at = now() WHERE id = '$own'")
        assertNothingChanges(administratorEmail) {
            listOf(null, REVIEWER).forEach { assertRefused(change(own, it, null), "role", "LAST_ADMINISTRATOR") }
        }
    }

    @Test
    fun `E01-REQ-28 two administrators leave, or remove each other, at the same time - one always stays`() {
        val emails = listOf(administratorEmail, newEmail())
        val tokens = listOf(administrator, createAdministrator(accounts, emails[1]))
        val ids = emails.map(accounts::accountIdOf)

        listOf(listOf(0, 1), listOf(1, 0)).forEach { targets ->
            repeat(20) {
                accounts.keepOnlyAdministrators(*emails.toTypedArray())
                val seen = ids.zip(tokens).map { (id, token) -> readAccountRole(token, id).path<String?>("lastRoleChange") }

                val answers = atTheSameTime(2) { index ->
                    val target = targets[index]
                    changeRole(tokens[index], ids[target], null, seen[target], VALID_PASSWORD, school)
                }.map { it.statusCode }.sorted()

                assertEquals(200, answers[0], "$answers")
                assertTrue(answers[1] in listOf(404, 422), "$answers")
                assertEquals(1, accounts.administrators().size)
            }
        }
    }

    @Test
    fun `giving the role of reviewer and of administrator at the same time changes once, without a deadlock`() {
        val tokens = listOf(administrator, createAdministrator(accounts))
        repeat(20) {
            val person = newEmail()
            val id = accounts.insertAccount("Ana", person, emailConfirmedAt = clock.instant())

            val answers = atTheSameTime(2) {
                if (it == 0) changeRole(tokens[0], id, REVIEWER, null)
                else changeRole(tokens[1], id, ADMINISTRATOR, null, VALID_PASSWORD, school)
            }

            assertEquals(listOf(200, 409), answers.map { it.statusCode }.sorted())
            assertEquals(1, accounts.roleHistoryOf(person).size)
        }
    }

    @Test
    fun `E01-REQ-25 who loses the role while the change waits for the lock gets a 404, and nothing changes`() {
        createAdministrator(accounts)
        administrator

        assertNothingChanges(email) {
            val answer = answerAfter(administratorEmail, null) { change(account, ADMINISTRATOR, null) }
            answer.then().statusCode(404)
        }
    }

    /** Pela API, o pedido já esperaria antes, ao conferir a senha. Aqui a espera é só a da conclusão. */
    @Test
    fun `E01-REQ-25 the conclusion itself waits for the lock, and sees that the author lost the role`() {
        createAdministrator(accounts)
        administrator
        val target = checkNotNull(AccountId.check(account))
        val author = checkNotNull(AccountId.check(accounts.accountIdOf(administratorEmail)))
        val text = RequestedRoleText(account, WrittenValue(ADMINISTRATOR), WrittenValue(null))
        val requested = checkNotNull(RequestedRole.check(text))

        assertNothingChanges(email) {
            val result = answerAfter(administratorEmail, null) {
                concludeRoleChange.withPassword(target, requested, author)
            }
            assertEquals(AccountRoleResult.NotAdministrator, result)
        }
    }

    @Test
    fun `E01-REQ-25 giving the role of reviewer, or undoing it, on who became administrator is a 409`() {
        val given = changed(changeRole(administrator, account, REVIEWER, null))
        val promoted = changed(change(account, ADMINISTRATOR, given))

        // "Desfazer" e a tela antiga mandam o que viram, sem a senha.
        listOf(null to given, REVIEWER to null, REVIEWER to given).forEach { (role, seen) ->
            changeRole(administrator, account, role, seen).then().statusCode(409)
        }
        assertEquals(promoted, accounts.roleHistoryOf(email).last().id)

        val other = newEmail()
        val id = accounts.insertAccount("Ana", other, emailConfirmedAt = clock.instant())
        answerAfter(other, ADMINISTRATOR) { changeRole(administrator, id, REVIEWER, null) }.then().statusCode(409)
        assertEquals(ADMINISTRATOR, accounts.roleOf(other))
    }

    @Test
    fun `a change seen too long ago is a 409 with any password or without it, and counts no failure`() {
        changed(change(account, ADMINISTRATOR, null))

        repeat(3) {
            listOf(null, WRONG_PASSWORD, VALID_PASSWORD).forEach { password ->
                change(account, null, null, password).then().statusCode(409)
            }
        }

        assertEquals(1, accounts.roleHistoryOf(email).size)
        signIn(administratorEmail, address = school).then().statusCode(201)
    }

    @Test
    fun `the same request twice at the same time changes once, with one line and one event`() {
        administrator
        repeat(5) {
            val person = newEmail()
            val id = accounts.insertAccount("Ana", person, emailConfirmedAt = clock.instant())

            val answers = atTheSameTime(2) { change(id, ADMINISTRATOR, null) }

            assertEquals(listOf(200, 200), answers.map { it.statusCode })
            val line = accounts.roleHistoryOf(person).single()
            assertEquals(setOf(line.id), answers.map(::changed).toSet())
            assertEquals(1, events.eventsAbout(UUID.fromString(line.id)).size)
        }
    }

    @Test
    fun `two administrators with the same screen - the second is told, with one line in the history`() {
        val other = createAdministrator(accounts)
        changed(change(account, ADMINISTRATOR, null))

        changeRole(other, account, ADMINISTRATOR, null, VALID_PASSWORD, school).then().statusCode(409)

        assertEquals(1, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `who takes the own role, or swaps it for reviewer, loses the Administration at once`() {
        createAdministrator(accounts)
        listOf(null, REVIEWER).forEach { role ->
            val own = newEmail()
            val session = createConfirmedAccount(accounts, own)
            accounts.changeRole(own, ADMINISTRATOR)
            val id = accounts.accountIdOf(own)

            val left = changeRole(session, id, role, null, VALID_PASSWORD, school)

            left.then().statusCode(200).body("role", equalTo(role)).body("onlyAdministrator", equalTo(false))
            readSession(session).then().statusCode(200).body("administrator", equalTo(false))
                .body("reviewer", equalTo(role == REVIEWER))
            changeRole(session, id, role, null, VALID_PASSWORD, school).then().statusCode(404)
            val line = accounts.roleHistoryOf(own).single()
            // Só quem ganhou o papel de Revisor é avisado.
            assertEquals(if (role == REVIEWER) 1 else 0, events.eventsAbout(UUID.fromString(line.id)).size)
        }
    }

    @Test
    fun `an account without the role gets a 404 for itself, 6 times, and no failure counts`() {
        listOf(null, REVIEWER).forEach { role ->
            val own = newEmail()
            val session = createAccount(email = own).cookie(SESSION_COOKIE)
            accounts.changeRole(own, role)
            val id = accounts.accountIdOf(own)

            assertNothingChanges(own) {
                repeat(6) {
                    changeRole(session, id, ADMINISTRATOR, null, WRONG_PASSWORD, school).then().statusCode(404)
                }
            }

            signIn(own, address = school).then().statusCode(201)
        }
    }

    private fun change(id: String, role: String?, seen: String?, password: String? = VALID_PASSWORD) =
        changeRole(administrator, id, role, seen, password, school)

    private fun changed(response: Response): String =
        response.then().statusCode(200).extract().jsonPath().getString("lastRoleChange")

    private fun assertRefused(response: Response, field: String, code: String) {
        response.then().statusCode(422).contentType("application/problem+json").header("Cache-Control", "no-store")
            .body("errors", equalTo(listOf(mapOf("field" to field, "code" to code))))
        assertFalse(response.headers.hasHeaderWithName("Set-Cookie"))
        listOf(VALID_PASSWORD, WRONG_PASSWORD, "@exemplo.com").forEach {
            assertFalse(response.body.asString().contains(it), response.body.asString())
        }
    }

    private fun assertMustWait(seconds: Int, response: Response) {
        response.then().statusCode(429).contentType("application/problem+json").header("Retry-After", "$seconds")
            .body("errors", hasSize<Any>(0))
        assertFalse(response.headers.hasHeaderWithName("Set-Cookie"))
    }

    private fun assertNothingChanges(vararg emails: String, action: () -> Unit) {
        // As contas são criadas ao serem lidas, e criar uma grava um evento.
        administrator
        account
        val state = { emails.map { accounts.roleOf(it) to accounts.roleHistoryOf(it).size } to events.countEvents() }
        val before = state()
        action()
        assertEquals(before, state())
    }

    /** Outra transação muda o papel de [locked] e só termina quando [request] já espera por ela. */
    private fun <T> answerAfter(locked: String, role: String?, request: () -> T): T =
        Executors.newSingleThreadExecutor().use { pool ->
            accounts.changeRoleWhile(locked, role) {
                val answer = pool.submit(Callable { request() })
                eventually("o pedido esperar a trava") { accounts.countWaitingForALock().takeIf { it > 0 } }
                answer
            }.get()
        }

    /** Os pedidos saem juntos, e cada um pode ganhar do outro. */
    private fun atTheSameTime(count: Int, action: (Int) -> Response): List<Response> {
        val start = CyclicBarrier(count)
        return Executors.newFixedThreadPool(count).use { pool ->
            pool.invokeAll(List(count) { Callable { start.await(); action(it) } }).map { it.get() }
        }
    }
}

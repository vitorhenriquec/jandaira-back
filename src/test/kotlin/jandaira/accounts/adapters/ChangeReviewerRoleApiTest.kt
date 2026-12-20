package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.changeRole
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.newEmail
import jandaira.accounts.readAccountRole
import jandaira.accounts.readSession
import jandaira.accounts.sendRoleChange
import jandaira.events.EventsDatabase
import org.hamcrest.Matchers.equalTo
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

/** A leitura da conta e a troca do papel no PostgreSQL de verdade, com o histórico e o evento do e-mail. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ChangeReviewerRoleApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    private val administratorEmail = newEmail()
    private val administrator by lazy { createAdministrator(accounts, administratorEmail) }
    private val email = newEmail()
    private val account by lazy { accounts.insertAccount("Élisa Nunes", email, emailConfirmedAt = clock.instant()) }

    @Test
    fun `E01-REQ-25 reads what the screen shows of the account, and nothing is kept by the browser`() {
        val response = readAccountRole(administrator, account)

        response.then().statusCode(200).contentType("application/json").header("Cache-Control", "no-store")
        val expected = mapOf(
            "id" to account, "name" to "Élisa Nunes", "email" to email, "role" to null, "emailConfirmed" to true,
            "lastRoleChange" to null, "onlyAdministrator" to false,
        )
        assertEquals(expected, response.jsonPath().getMap<String, Any?>(""))
        val unconfirmed = accounts.insertAccount("Davi", newEmail())
        readAccountRole(administrator, unconfirmed).then().statusCode(200).body("emailConfirmed", equalTo(false))
    }

    @Test
    fun `E01-REQ-25 the next request of an open session already reads each change`() {
        val person = newEmail()
        val session = createConfirmedAccount(accounts, person)
        val id = accounts.accountIdOf(person)
        readSession(session).then().body("reviewer", equalTo(false))

        val given = changed(changeRole(administrator, id, REVIEWER, null))
        readSession(session).then().body("reviewer", equalTo(true)).body("administrator", equalTo(false))

        changed(changeRole(administrator, id, null, given))
        readSession(session).then().body("reviewer", equalTo(false))
    }

    @Test
    fun `giving, taking and undoing write three lines, with before, after, when and who`() {
        val times = mutableListOf(clock.instant())
        val given = changeRole(administrator, account, REVIEWER, null)
        given.then().statusCode(200).header("Cache-Control", "no-store").body("role", equalTo(REVIEWER))
            .body("email", equalTo(email))
        clock.advance(Duration.ofSeconds(5)).also { times += clock.instant() }
        val taken = changeRole(administrator, account, null, changed(given))
        taken.then().statusCode(200).body("role", nullValue())
        // Sem adiantar o relógio: a ordem é a das linhas, e não a da hora, que se repete.
        times += clock.instant()
        val undone = changeRole(administrator, account, REVIEWER, changed(taken))

        val history = accounts.roleHistoryOf(email)
        assertEquals(listOf(null to REVIEWER, REVIEWER to null, null to REVIEWER), history.map { it.roleBefore to it.roleAfter })
        assertEquals(times, history.map { it.changedAt })
        assertEquals(setOf(accounts.accountIdOf(administratorEmail)), history.map { it.changedBy }.toSet())
        assertTrue(history.all { it.changedBySystem == null })
        assertEquals(listOf(given, taken, undone).map(::changed), history.map { it.id })
        readAccountRole(administrator, account).then().body("lastRoleChange", equalTo(history.last().id))
        // Só quem ganha o papel gera um evento, com a linha do histórico e quem deu, e mais nada.
        assertEquals(listOf(1, 0, 1), history.map { events.eventsAbout(UUID.fromString(it.id)).size })
        val event = events.eventsAbout(UUID.fromString(history[0].id)).single()
        assertEquals("accounts.role-granted" to accounts.accountIdOf(administratorEmail), event.type to event.actorId)
    }

    @Test
    fun `E01-REQ-27 an account without the e-mail confirmed is refused, and nothing changes`() {
        val unconfirmed = newEmail()
        val id = accounts.insertAccount("Davi Rocha", unconfirmed)
        administrator
        val eventsBefore = events.countEvents()

        assertRefused(422, changeRole(administrator, id, REVIEWER, null))

        assertNull(accounts.roleOf(unconfirmed))
        assertTrue(accounts.roleHistoryOf(unconfirmed).isEmpty())
        assertEquals(eventsBefore, events.countEvents())
    }

    @Test
    fun `an error while writing the history leaves the role as it was, without history nor event`() {
        administrator
        val eventsBefore = events.countEvents()
        val constraint = "refuse_this_account"
        accounts.executeAsTheApi(
            "ALTER TABLE accounts.role_history ADD CONSTRAINT $constraint CHECK (account_id <> '$account') NOT VALID",
        )
        try {
            assertRefused(500, changeRole(administrator, account, REVIEWER, null))
        } finally {
            accounts.executeAsTheApi("ALTER TABLE accounts.role_history DROP CONSTRAINT $constraint")
        }

        assertNull(accounts.roleOf(email))
        assertTrue(accounts.roleHistoryOf(email).isEmpty())
        assertEquals(eventsBefore, events.countEvents())
        changeRole(administrator, account, REVIEWER, null).then().statusCode(200)
    }

    @Test
    fun `an error while writing the event leaves the role and the history as they were`() {
        administrator
        val constraint = "refuse_role_events"
        accounts.executeAsTheApi(
            "ALTER TABLE events.outbox ADD CONSTRAINT $constraint CHECK (type <> 'accounts.role-granted') NOT VALID",
        )
        try {
            assertRefused(500, changeRole(administrator, account, REVIEWER, null))
        } finally {
            accounts.executeAsTheApi("ALTER TABLE events.outbox DROP CONSTRAINT $constraint")
        }

        assertNull(accounts.roleOf(email))
        assertTrue(accounts.roleHistoryOf(email).isEmpty())
    }

    @Test
    fun `the same request twice at the same time changes once, with one line and one event`() {
        administrator
        repeat(5) {
            val person = newEmail()
            val id = accounts.insertAccount("Ana", person, emailConfirmedAt = clock.instant())

            val answers = atTheSameTime(2) { changeRole(administrator, id, REVIEWER, null) }

            assertEquals(listOf(200, 200), answers.map { it.statusCode })
            val line = accounts.roleHistoryOf(person).single()
            assertEquals(setOf(line.id), answers.map(::changed).toSet())
            assertEquals(1, events.eventsAbout(UUID.fromString(line.id)).size)
        }
    }

    @Test
    fun `E01-REQ-25 two administrators at the same time - one changes the role, and the other is told`() {
        val tokens = listOf(administrator, createAdministrator(accounts))
        repeat(5) {
            val person = newEmail()
            val id = accounts.insertAccount("Ana", person, emailConfirmedAt = clock.instant())

            val answers = atTheSameTime(2) { changeRole(tokens[it], id, REVIEWER, null) }

            assertEquals(listOf(200, 409), answers.map { it.statusCode }.sorted())
            assertRefused(409, answers.single { it.statusCode == 409 })
            assertEquals(1, accounts.roleHistoryOf(person).size)
        }
    }

    @Test
    fun `a change seen too long ago is refused, even when the role is again the one that was seen`() {
        val given = changed(changeRole(administrator, account, REVIEWER, null))
        changed(changeRole(administrator, account, null, given))

        // O primeiro é o pedido de "dar" que volta depois de "Desfazer".
        listOf(null, given).forEach { assertRefused(409, changeRole(administrator, account, REVIEWER, it)) }

        assertNull(accounts.roleOf(email))
        assertEquals(2, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `the role the account already has changes nothing`() {
        changeRole(administrator, account, null, null).then().statusCode(200).body("lastRoleChange", nullValue())
        val given = changed(changeRole(administrator, account, REVIEWER, null))

        assertEquals(given, changed(changeRole(administrator, account, REVIEWER, given)))

        assertEquals(1, accounts.roleHistoryOf(email).size)
    }

    @Test
    fun `E01-REQ-25 a reviewer and an account without a role get a 404, for themselves and for others`() {
        listOf(null, REVIEWER).forEach { role ->
            val own = newEmail()
            val session = createConfirmedAccount(accounts, own)
            accounts.changeRole(own, role)
            listOf(account, accounts.accountIdOf(own)).forEach { target ->
                assertRefused(404, readAccountRole(session, target))
                listOf(REVIEWER, null).forEach { assertRefused(404, changeRole(session, target, it, null)) }
            }
            assertEquals(role, accounts.roleOf(own))
            assertTrue(accounts.roleHistoryOf(own).isEmpty())
        }
        assertNull(accounts.roleOf(email))
        assertTrue(accounts.roleHistoryOf(email).isEmpty())
    }

    @Test
    fun `without a session, gets a 401`() {
        listOf(null, "inventado").forEach {
            assertRefused(401, readAccountRole(it, account))
            assertRefused(401, changeRole(it, account, REVIEWER, null))
        }
        assertNull(accounts.roleOf(email))
    }

    @Test
    fun `an unreadable request is a 400 only for the administrator - for the others, the refusal comes first`() {
        val own = newEmail()
        val reviewer = createAccount(email = own).cookie(SESSION_COOKIE)
        accounts.changeRole(own, REVIEWER)
        val unreadable = listOf(
            "{}", "[]", "null", "\"REVIEWER\"", "5",
            """{"role":"REVIEWER"}""", """{"lastRoleChange":null}""",
            """{"role":"administrator","lastRoleChange":null}""", """{"role":"xyz","lastRoleChange":null}""",
            """{"role":"","lastRoleChange":null}""", """{"role":1,"lastRoleChange":null}""",
            """{"role":["REVIEWER"],"lastRoleChange":null}""",
            """{"role":"REVIEWER","lastRoleChange":"xyz"}""", """{"role":"REVIEWER","lastRoleChange":""}""",
            """{"role":"REVIEWER","lastRoleChange":7}""",
            """{"role":"REVIEWER","lastRoleChange":null,"password":7}""",
            """{"role":"REVIEWER","lastRoleChange":null,"password":["xyz"]}""",
            """{"role":"ADMINISTRATOR","lastRoleChange":null,"password":{"xyz":"xyz"}}""",
        )

        unreadable.forEach { body ->
            assertRefused(401, sendRoleChange(null, account, body))
            assertRefused(404, sendRoleChange(reviewer, account, body))
            val refused = sendRoleChange(administrator, account, body)
            assertRefused(400, refused)
            assertFalse(refused.body.asString().contains("xyz"), refused.body.asString())
        }

        assertNull(accounts.roleOf(email))
        assertTrue(accounts.roleHistoryOf(email).isEmpty())
    }

    @Test
    fun `an unreadable or unknown identifier is a 404, and a 401 without a session`() {
        listOf("abc", "1-1-1-1-1", "${UUID.randomUUID()}").forEach {
            assertRefused(401, readAccountRole(null, it))
            assertRefused(401, changeRole(null, it, REVIEWER, null))
            assertRefused(404, readAccountRole(administrator, it))
            assertRefused(404, changeRole(administrator, it, REVIEWER, null))
        }
    }

    @Test
    fun `without the CSRF header, gets a 403, and broken JSON gets a 400`() {
        given().cookie(SESSION_COOKIE, administrator).contentType(ContentType.JSON)
            .body("""{"role":"REVIEWER","lastRoleChange":null}""").put("/api/v1/accounts/$account/role")
            .then().statusCode(403)
        assertRefused(400, sendRoleChange(administrator, account, """{"role":"""))
        assertNull(accounts.roleOf(email))
    }

    @Test
    fun `the contract describes the reading, the change and the nulls`() {
        val contract = given().accept("application/json").get("/q/openapi").jsonPath()
        val read = contract.getMap<String, Any>("paths.'/api/v1/accounts/{id}'.get")
        assertEquals("readAccountRole", read["operationId"])
        assertEquals(setOf("200", "401", "404"), (read["responses"] as Map<*, *>).keys)
        val change = contract.getMap<String, Any>("paths.'/api/v1/accounts/{id}/role'.put")
        assertEquals("changeAccountRole", change["operationId"])
        assertEquals(setOf("200", "400", "401", "403", "404", "409", "422", "429"), (change["responses"] as Map<*, *>).keys)
        val request = contract.getMap<String, Any>("components.schemas.ChangeRoleRequest")
        assertEquals(setOf("role", "lastRoleChange", "password"), (request["properties"] as Map<*, *>).keys)
        assertEquals(setOf("role", "lastRoleChange"), (request["required"] as List<*>).toSet())
        val wait = "paths.'/api/v1/accounts/{id}/role'.put.responses.'429'.headers.'Retry-After'"
        assertEquals("integer" to true, contract.getString("$wait.schema.type") to contract.getBoolean("$wait.required"))
        listOf("ChangeRoleRequest", "AccountRole").forEach {
            val roles = contract.getList<String?>("components.schemas.$it.properties.role.enum").filterNotNull()
            assertEquals(listOf(REVIEWER, "ADMINISTRATOR"), roles, it)
        }
    }

    private fun changed(response: Response): String =
        response.then().statusCode(200).extract().jsonPath().getString("lastRoleChange")

    private fun assertRefused(status: Int, response: Response) {
        response.then().statusCode(status).contentType("application/problem+json").body("status", equalTo(status))
            .header("Cache-Control", "no-store")
        val body = response.body.asString()
        listOf("@exemplo.com", "Nunes", "Rocha", account).forEach { assertFalse(body.contains(it), body) }
    }

    /** Os pedidos saem juntos, e cada um pode ganhar do outro. */
    private fun atTheSameTime(count: Int, action: (Int) -> Response): List<Response> {
        val start = CyclicBarrier(count)
        return Executors.newFixedThreadPool(count).use { pool ->
            pool.invokeAll(List(count) { Callable { start.await(); action(it) } }).map { it.get() }
        }
    }
}

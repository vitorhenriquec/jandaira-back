package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.domain.Role
import jandaira.accounts.listAccounts
import jandaira.accounts.newEmail
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** A lista de usuários no PostgreSQL de verdade. O banco é dividido: cada teste procura só as contas com a marca dele. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ListAccountsApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    private val mark = "m" + UUID.randomUUID().toString().replace("-", "")
    private val administrator by lazy { createAdministrator(accounts) }

    @Test
    fun `E01-REQ-26 - an account without the role gets a 404, without any account`() {
        val email = newEmail()
        val token = createAccount(name = "Ana $mark", email = email).cookie(SESSION_COOKIE)

        listOf(null, "REVIEWER").forEach {
            accounts.changeRole(email, it)
            assertRefused(404, listAccounts(token))
            // A recusa vem antes de olhar os parâmetros.
            assertRefused(404, listAccounts(token, "size" to "101"))
        }
    }

    @Test
    fun `E01-REQ-26 - without a session, gets a 401, without any account`() {
        assertRefused(401, listAccounts())
        assertRefused(401, listAccounts("inventado"))
        assertRefused(401, listAccounts(null, "page" to "abc"))
    }

    @Test
    fun `the role lost while the session is open counts on the next request`() {
        val email = newEmail()
        val token = createAdministrator(accounts, email)
        listAccounts(token).then().statusCode(200)

        accounts.changeRole(email, null)

        assertRefused(404, listAccounts(token))
    }

    @Test
    fun `gives only what the screen shows of each account, and nothing is kept by the browser`() {
        val id = add("Ana", role = "REVIEWER", emailConfirmedAt = Instant.now())
        val unconfirmed = add("Bia")

        val response = listMine()

        response.then().statusCode(200).contentType("application/json").header("Cache-Control", "no-store")
            .body("total", equalTo(2))
        val items = response.jsonPath().getList<Map<String, Any?>>("items")
        val fields = setOf("id", "name", "email", "role", "emailConfirmed")
        items.forEach { assertEquals(fields, it.keys) }
        assertEquals(setOf("items", "total"), response.jsonPath().getMap<String, Any?>("").keys)
        assertEquals(listOf(id, "REVIEWER", true), listOf(items[0]["id"], items[0]["role"], items[0]["emailConfirmed"]))
        assertEquals(listOf(unconfirmed, null, false), listOf(items[1]["id"], items[1]["role"], items[1]["emailConfirmed"]))
    }

    @Test
    fun `sorts by name without difference of accent or case, and by the date of the sign-up`() {
        val start = Instant.parse("2026-12-01T12:00:00Z")
        add("Bruno", createdAt = start.plusSeconds(60))
        add("Álvaro", createdAt = start)
        add("ana", createdAt = start.plusSeconds(120))

        assertEquals(listOf("Álvaro", "ana", "Bruno"), firstNamesOf(listMine()))
        assertEquals(listOf("Álvaro", "ana", "Bruno"), firstNamesOf(listMine("sort" to "NAME_ASC")))
        assertEquals(listOf("Bruno", "ana", "Álvaro"), firstNamesOf(listMine("sort" to "NAME_DESC")))
        assertEquals(listOf("ana", "Bruno", "Álvaro"), firstNamesOf(listMine("sort" to "NEWEST")))
        assertEquals(listOf("Álvaro", "Bruno", "ana"), firstNamesOf(listMine("sort" to "OLDEST")))
    }

    @Test
    fun `accounts that tie never repeat nor go missing between pages`() {
        val createdAt = Instant.parse("2026-12-01T12:00:00Z")
        val ids = List(3) { add("Ana", createdAt = createdAt) }.sorted()

        listOf("NAME_ASC", "NAME_DESC", "NEWEST", "OLDEST").forEach { sort ->
            val found = (0..2).flatMap { idsOf(listMine("sort" to sort, "size" to 1, "page" to it)) }
            assertEquals(ids, found, sort)
        }
    }

    @Test
    fun `shows only the accounts with the role asked for`() {
        add("Ana")
        add("Bia", role = "REVIEWER")
        add("Caio", role = "ADMINISTRATOR")

        assertEquals(listOf("Bia"), firstNamesOf(listMine("role" to "REVIEWER")))
        listMine("role" to "ADMINISTRATOR").then().body("total", equalTo(1))
        assertEquals(listOf("Ana", "Bia", "Caio"), firstNamesOf(listMine()))
    }

    @Test
    fun `E01-REQ-36 - finds part of the name or of the e-mail, without difference of accent or case`() {
        val elisa = add("Élisa Nunes", email = "prof.$mark@exemplo.com")
        add("Bruno Nunes")

        listOf("elisa", "ÉLISA", "lis").forEach { assertEquals(listOf(elisa), idsOf(searchMine(it)), it) }
        assertEquals(listOf(elisa), idsOf(listAccounts(administrator, "search" to "PROF.${mark.take(20)}")))
    }

    @Test
    fun `finds only the accounts that have all the words, each one in the name or in the e-mail`() {
        val elisa = add("Élisa Nunes", email = "prof.$mark@exemplo.com")
        add("Bruno Nunes")

        assertEquals(listOf(elisa), idsOf(searchMine("nunes elisa")))
        assertEquals(listOf(elisa), idsOf(searchMine("  elisa   prof. ")))
    }

    @Test
    fun `percent and underscore are letters like the others`() {
        val percent = add("Cem % Ana")
        val underscore = add("Bia", email = "bia_$mark@exemplo.com")
        add("Caio")

        assertEquals(listOf(percent), idsOf(searchMine("%")))
        assertEquals(listOf(underscore), idsOf(searchMine("_")))
    }

    @Test
    fun `a search with only spaces is the same as no search`() {
        val all = listAccounts(administrator).jsonPath().getInt("total")
        listAccounts(administrator, "search" to "  ").then().statusCode(200).body("total", equalTo(all))
        listAccounts(administrator, "search" to "").then().statusCode(200).body("total", equalTo(all))
    }

    @Test
    fun `INV-11 - gives 20 accounts a page unless asked otherwise, and always the total`() {
        repeat(45) { add("Ana %02d".format(it)) }

        assertEquals(List(20) { "%02d".format(it) }, secondNamesOf(listMine()))
        assertEquals(List(5) { "%02d".format(40 + it) }, secondNamesOf(listMine("page" to 2)))
        assertEquals(45, idsOf(listMine("size" to 100)).size)
        listMine("page" to 1, "size" to 10).then().body("total", equalTo(45)).body("items.size()", equalTo(10))
    }

    @Test
    fun `beyond the last page, there are no accounts, but the total is right`() {
        repeat(3) { add("Ana") }

        listMine("page" to 99).then().statusCode(200).body("items.size()", equalTo(0)).body("total", equalTo(3))
    }

    @Test
    fun `a value that is not foreseen is a 400 that does not repeat it`() {
        listOf(
            "size" to "101", "size" to "0", "size" to "muitos", "page" to "-1", "page" to "abc",
            "sort" to "xyz", "role" to "xyz", "search" to "a".repeat(255),
        ).forEach { (name, value) ->
            val response = listAccounts(administrator, name to value)
            assertRefused(400, response)
            assertFalse(listOf("101", "muitos", "abc", "xyz", "aaa").any(response.body.asString()::contains), "$name=$value")
        }
    }

    @Test
    fun `the contract describes the list and its values`() {
        val contract = given().accept("application/json").get("/q/openapi").jsonPath()
        val operation = contract.getMap<String, Any>("paths.'/api/v1/accounts'.get")
        assertEquals("listAccounts", operation["operationId"])
        assertEquals(setOf("200", "400", "401", "404"), (operation["responses"] as Map<*, *>).keys)
        val names = (operation["parameters"] as List<*>).map { (it as Map<*, *>)["name"] }
        assertEquals(setOf("search", "role", "sort", "page", "size"), names.toSet())
        assertTrue((operation["parameters"] as List<*>).none { (it as Map<*, *>)["required"] == true })
        val role = contract.getMap<String, Any>("components.schemas.ListedAccount.properties.role")
        assertEquals(Role.entries.map { it.name }, role["enum"])
        assertTrue(contract.getMap<String, Any>("paths.'/api/v1/accounts'").containsKey("post"))
    }

    private fun add(
        name: String,
        email: String = "${UUID.randomUUID()}@exemplo.com",
        role: String? = null,
        emailConfirmedAt: Instant? = null,
        createdAt: Instant = Instant.now(),
    ) = accounts.insertAccount("$name $mark", email, role, emailConfirmedAt, createdAt)

    private fun listMine(vararg parameters: Pair<String, Any>) =
        listAccounts(administrator, "search" to mark, *parameters)

    private fun searchMine(text: String) = listAccounts(administrator, "search" to "$text $mark")

    private fun idsOf(response: Response): List<String> =
        response.then().statusCode(200).extract().jsonPath().getList("items.id")

    private fun namesOf(response: Response): List<String> =
        response.then().statusCode(200).extract().jsonPath().getList("items.name")

    private fun firstNamesOf(response: Response) = namesOf(response).map { it.substringBefore(" ") }

    private fun secondNamesOf(response: Response) = namesOf(response).map { it.split(" ")[1] }

    private fun assertRefused(status: Int, response: Response) {
        response.then().statusCode(status).contentType("application/problem+json").body("status", equalTo(status))
            .header("Cache-Control", "no-store")
        val body = response.body.asString()
        listOf("items", "total", "@exemplo.com", mark).forEach { assertFalse(body.contains(it), body) }
    }
}

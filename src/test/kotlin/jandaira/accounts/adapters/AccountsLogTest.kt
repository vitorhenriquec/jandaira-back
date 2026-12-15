package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import jandaira.DATABASE_CONTAINER
import jandaira.ServicesTestResource
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.closeSession
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.signIn
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.testcontainers.DockerClientFactory
import org.testcontainers.utility.LogUtils
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.logging.Handler
import java.util.logging.LogManager
import java.util.logging.LogRecord
import java.util.logging.Logger

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AccountsLogTest {
    @Test
    fun `the log never shows name, password, e-mail or session code`() {
        val email = newEmail()
        val name = "Ana Nome Que Não Vai Para o Log"
        val refusedPassword = "bola#73fim"
        var token = ""
        var signInToken = ""

        val log = logWhile {
            token = createAccount(name = name, email = email).cookie(SESSION_COOKIE)
            createAccount(email = email).then().statusCode(409)
            createAccount(email = email, password = refusedPassword).then().statusCode(422)
            sendRaw("""{"name":"Ana","email":"$email","password":$VALID_PASSWORD}""")
            sendRaw("""{"name":"Ana","email":"$email","password":{"a":"$VALID_PASSWORD"}}""")
            signInToken = signIn(email).cookie(SESSION_COOKIE)
            signIn(email, refusedPassword).then().statusCode(401)
            signIn("outra-$email").then().statusCode(401)
            sendRaw("""{"email":"$email","password":$VALID_PASSWORD}""", "/api/v1/session")
            closeSession(token).then().statusCode(204)
            closeSession(token).then().statusCode(204)
            given().cookie(SESSION_COOKIE, token).delete("/api/v1/session").then().statusCode(403)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        listOf(name, email, VALID_PASSWORD, refusedPassword, token, signInToken)
            .forEach { assertFalse(log.contains(it), log) }
    }

    @Test
    fun `the log never shows e-mail, network or key when there are too many attempts`() {
        val email = newEmail()
        val address = newNetwork()
        val anotherAddress = "2001:db8:aaaa:bbbb::1"
        val key = ConfigProvider.getConfig().getValue("contas.chave-hmac", String::class.java)

        val log = logWhile {
            repeat(5) { signIn(email, "errada", address = address).then().statusCode(401) }
            signIn(email, address = address).then().statusCode(429)
            signIn(email, "errada", address = anotherAddress).then().statusCode(401)
            // Nem um endereço que não é IP, que o Caddy nunca escreveria, aparece na falha.
            signIn(email, address = "endereco-$address").then().statusCode(500)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        listOf(email, address, "2001:db8", key).forEach { assertFalse(log.contains(it), log) }
    }

    @Test
    fun `the log never shows SQL nor data when requests compete for the database`() {
        val email = newEmail()
        val address = newNetwork()

        val log = logWhile {
            val signUps = atTheSameTime(8) { createAccount(email = email).statusCode }
            val failures = atTheSameTime(8) { signIn(email, "errada", address = address).statusCode }
            assertTrue(signUps.contains(409) && failures.contains(429), "os pedidos não chegaram a competir")
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        // Ligado, o Hibernate escreveria o SQL direto na saída padrão, que este teste não consegue ler.
        assertFalse(ConfigProvider.getConfig().getValue("quarkus.hibernate-orm.log.sql", Boolean::class.java))
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        listOf(email, address).forEach { assertFalse(log.contains(it), log) }
        // Um e-mail recusado pela regra única sairia aqui, em "Key (email)=(...)".
        val databaseLog = databaseLog()
        listOf(email, "accounts_email_key").forEach { assertFalse(databaseLog.contains(it), databaseLog) }
    }

    private fun databaseLog(): String = LogUtils.getOutput(
        DockerClientFactory.instance().client(),
        ConfigProvider.getConfig().getValue(DATABASE_CONTAINER, String::class.java),
    )

    private fun atTheSameTime(count: Int, action: () -> Int): List<Int> =
        Executors.newFixedThreadPool(count).use { pool ->
            pool.invokeAll(List(count) { Callable(action) }).map { it.get() }
        }

    /** JSON quebrado: o erro do leitor costuma trazer um pedaço do que foi enviado. */
    private fun sendRaw(body: String, path: String = "/api/v1/accounts") {
        val response = given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body(body)
            .post(path)
        response.then().statusCode(400).contentType("application/problem+json")
        assertFalse(response.body.asString().contains("Bola"), response.body.asString())
    }

    private fun logWhile(action: () -> Unit): String {
        val lines = ConcurrentLinkedQueue<String>()
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                lines += "${record.message} ${record.parameters?.toList()} ${record.thrown?.stackTraceToString()}"
            }
            override fun flush() = Unit
            override fun close() = Unit
        }
        val root = LogManager.getLogManager().getLogger("")
        root.addHandler(handler)
        try {
            action()
        } finally {
            root.removeHandler(handler)
        }
        return lines.joinToString("\n")
    }
}

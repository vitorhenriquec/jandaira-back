package jandaira.accounts.adapters

import com.github.dockerjava.api.async.ResultCallback
import com.github.dockerjava.api.model.Frame
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import jakarta.inject.Inject
import jandaira.DATABASE_CONTAINER
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.changeRole
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.closeSession
import jandaira.accounts.confirmEmail
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.listAccounts
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readAccountRole
import jandaira.accounts.readEmailConfirmation
import jandaira.accounts.readSession
import jandaira.accounts.requestConfirmationEmail
import jandaira.accounts.requestPasswordResetCode
import jandaira.accounts.sendRoleChange
import jandaira.accounts.signIn
import jandaira.events.EventsDatabase
import jandaira.eventually
import jandaira.logWhile
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.testcontainers.DockerClientFactory
import org.testcontainers.utility.LogUtils
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.logging.Logger

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AccountsLogTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Test
    fun `the log never shows e-mail, name, link, code nor SQL while the confirmation message is sent`() {
        val mailbox = Mailbox()
        val name = "Ana Nome Que Não Vai Para o Log"
        val email = newEmail()
        val refusedEmail = newEmail()

        val log = logWhile {
            createAccount(name = name, email = email).then().statusCode(201)
            mailbox.first(email)
            // Uma recusa do servidor de e-mail, cuja mensagem traz o endereço.
            mailbox.refuseRecipients(true)
            try {
                createAccount(name = name, email = refusedEmail).then().statusCode(201)
                eventually("tentar enviar") { accounts.confirmationOf(refusedEmail) }
                Thread.sleep(1_500)
            } finally {
                mailbox.refuseRecipients(false)
            }
            mailbox.first(refusedEmail)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        assertTrue(log.contains("nova tentativa"), "a recusa não chegou ao log")
        val links = listOf(email, refusedEmail).flatMap { mailbox.all(it) }.map { it.link }
        val secrets = listOf(name, email, refusedEmail) + links + links.map { it.substringAfter('#') }
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        secrets.forEach { assertFalse(log.contains(it), log) }
        val databaseLog = databaseLog()
        secrets.forEach { assertFalse(databaseLog.contains(it), databaseLog) }
    }

    @Test
    fun `the log never shows the code of the link nor the e-mail while the link is opened and confirmed`() {
        val mailbox = Mailbox()
        val name = "Ana Nome Que Não Vai Para o Log"
        val email = newEmail()
        createAccount(name = name, email = email).then().statusCode(201)
        val code = mailbox.first(email).code
        eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }

        val log = logWhile {
            readEmailConfirmation(code).then().statusCode(200)
            confirmEmail(code).then().statusCode(204)
            readEmailConfirmation(code).then().statusCode(410)
            confirmEmail(code).then().statusCode(410)
            confirmEmail("inventado-$code").then().statusCode(410)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        listOf(name, email, code).forEach { assertFalse(log.contains(it), log) }
        val databaseLog = databaseLog()
        listOf(email, code).forEach { assertFalse(databaseLog.contains(it), databaseLog) }
    }

    @Test
    fun `the log never shows e-mail, name, session code nor key while a new message is requested or refused`() {
        val mailbox = Mailbox()
        val name = "Ana Nome Que Não Vai Para o Log"
        val email = newEmail()
        val token = createAccount(name = name, email = email).cookie(SESSION_COOKIE)
        val key = ConfigProvider.getConfig().getValue("contas.chave-hmac", String::class.java)

        val log = logWhile {
            requestConfirmationEmail(token).then().statusCode(429)
            clock.advance(Duration.ofMinutes(1))
            requestConfirmationEmail(token).then().statusCode(202)
            requestConfirmationEmail(token).then().statusCode(429)
            eventually("chegar a mensagem nova") { mailbox.all(email).takeIf { it.size == 2 } }
            requestConfirmationEmail("inventado-$token").then().statusCode(401)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        val links = mailbox.all(email).map { it.link }
        val secrets = listOf(name, email, token, key) + links
        secrets.forEach { assertFalse(log.contains(it), log) }
        val databaseLog = databaseLog()
        listOf(email, token).forEach { assertFalse(databaseLog.contains(it), databaseLog) }
    }

    @Inject
    lateinit var hmac: AccountHmac

    @Test
    fun `the log never shows e-mail, code, permission nor password while the password is reset`() {
        val mailbox = Mailbox()
        val steps = PasswordResetSteps(accounts, hmac)
        val email = newEmail()
        val unknown = newEmail()
        val newPassword = "Nuvem#82kt"
        val token = createAccount(email = email).cookie(SESSION_COOKIE)
        val codeKey = ConfigProvider.getConfig().getValue("contas.chave-hmac-codigo", String::class.java)
        val address = newNetwork()
        var code = ""
        var permission = ""

        val log = logWhile {
            requestPasswordResetCode(unknown, address).then().statusCode(202)
            requestPasswordResetCode(unknown, address).then().statusCode(429)
            requestPasswordResetCode(email.substringBefore(".com")).then().statusCode(422)
            code = steps.requestAndReceiveCode(email)
            checkPasswordResetCode(email, "000000".takeIf { it != code } ?: "111111").then().statusCode(422)
            checkPasswordResetCode(unknown, code).then().statusCode(422)
            repeat(4) { checkPasswordResetCode(unknown, code) }
            checkPasswordResetCode(unknown, code).then().statusCode(410)
            permission = steps.permissionOf(checkPasswordResetCode(email, code))
            changePasswordByCode("bola#73fim", permission).then().statusCode(422)
            changePasswordByCode(newPassword, permission, token).then().statusCode(204)
            checkPasswordResetCode(email, code).then().statusCode(410)
            changePasswordByCode(newPassword, permission).then().statusCode(410)
            eventually("descartar o pedido sem conta") { steps.requestsOf(unknown).single().discardedAt }
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        val shownCode = "${code.take(3)} ${code.drop(3)}"
        val secrets = listOf(email, unknown, address, code, shownCode, permission, newPassword, VALID_PASSWORD, token, codeKey)
        secrets.forEach { assertFalse(log.contains(it), log) }
        assertEquals(1, mailbox.resetMessages(email).size)
        val databaseLog = databaseLog()
        listOf(email, unknown, address, code, permission).forEach { assertFalse(databaseLog.contains(it), databaseLog) }
    }

    @Test
    fun `AD-27 the log never shows the e-mail, not even when the notice of the changed password is refused`() {
        val mailbox = Mailbox()
        val name = "Ana Nome Que Não Vai Para o Log"
        val email = newEmail()
        val newPassword = "Nuvem#82kt"
        createAccount(name = name, email = email).then().statusCode(201)
        val permission = PasswordResetSteps(accounts, hmac).permissionFor(email)

        val log = logWhile {
            // Uma recusa do servidor de e-mail, cuja mensagem traz o endereço.
            mailbox.refuseRecipients(true)
            try {
                changePasswordByCode(newPassword, permission).then().statusCode(204)
                Thread.sleep(2_500)
            } finally {
                mailbox.refuseRecipients(false)
            }
            eventually("chegar o aviso") { mailbox.allWith(PASSWORD_CHANGED_SUBJECT, email).firstOrNull() }
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        assertTrue(log.contains("accounts.password-changed não foi tratado"), "a recusa não chegou ao log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        val databaseLog = databaseLog()
        listOf(name, email, permission, newPassword).forEach {
            assertFalse(log.contains(it), log)
            assertFalse(databaseLog.contains(it), databaseLog)
        }
    }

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
    fun `AD-27 the log never shows e-mail, network or key when there are too many sign-ups`() {
        val email = newEmail()
        val refusedEmail = newEmail()
        val address = newNetwork()
        val anotherAddress = "2001:db8:cccc:dddd::1"
        val key = ConfigProvider.getConfig().getValue("contas.chave-hmac", String::class.java)

        val log = logWhile {
            createAccount(email = email, address = address).then().statusCode(201)
            val statuses = atTheSameTime(24) { createAccount(email = email, address = address).statusCode }
            assertEquals(mapOf(409 to 20, 429 to 4), statuses.groupingBy { it }.eachCount())
            createAccount(email = refusedEmail, address = address).then().statusCode(429)
            createAccount(email = email, address = anotherAddress).then().statusCode(409)
            // Nem um endereço que não é IP, que o Caddy nunca escreveria, aparece na falha.
            createAccount(email = email, address = "endereco-$address").then().statusCode(500)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        val databaseLog = databaseLog()
        listOf(email, refusedEmail, address, "2001:db8:cccc", key).forEach {
            assertFalse(log.contains(it), log)
            assertFalse(databaseLog.contains(it), databaseLog)
        }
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

    @Test
    fun `the log never shows what was searched, not even when the request or the database fails`() {
        val token = createAdministrator(accounts)
        val person = "buscada-${UUID.randomUUID()}"
        val email = "$person@exemplo.com"

        val log = logWhile {
            listAccounts(token, "search" to email).then().statusCode(200)
            listAccounts(token, "search" to email, "page" to "abc").then().statusCode(400)
            listAccounts(token, "search" to "$email\u0000").then().statusCode(400)
            listAccounts(null, "search" to email).then().statusCode(401)
            sendUnreadableAddress("/api/v1/accounts?search=$email%zz", token)
            withoutTheSearchFunction {
                listAccounts(token, "search" to email).then().statusCode(500)
            }
            withTheDatabaseStopped {
                assertNotEquals(200, searchForAWhile(token, email))
            }
            listAccounts(token, "search" to email).then().statusCode(200)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        assertTrue(log.contains("Falha inesperada ao atender um pedido"), "nenhuma falha chegou ao log")
        assertFalse(log.contains(person), log)
        val databaseLog = databaseLog()
        assertTrue(databaseLog.contains("common.search_text"), "a falha da busca não chegou ao log do banco")
        assertFalse(databaseLog.contains(person), databaseLog)
    }

    @Test
    fun `the log never shows name nor e-mail while a role is read, given, refused and told`() {
        val mailbox = Mailbox()
        val name = "Ana Nome Que Não Vai Para o Log"
        val email = newEmail()
        val unconfirmed = newEmail()
        val token = createAdministrator(accounts)
        val account = accounts.insertAccount(name, email, emailConfirmedAt = clock.instant())
        val other = accounts.insertAccount(name, unconfirmed)

        val log = logWhile {
            readAccountRole(token, account).then().statusCode(200)
            changeRole(token, other, "REVIEWER", null).then().statusCode(422)
            sendRoleChange(token, account, """{"role":"$email","lastRoleChange":null}""").then().statusCode(400)
            sendRoleChange(token, account, """{"role":"$email""").then().statusCode(400)
            readAccountRole(token, email).then().statusCode(404)
            // Uma recusa do servidor de e-mail, cuja mensagem traz o endereço.
            mailbox.refuseRecipients(true)
            try {
                changeRole(token, account, "REVIEWER", null).then().statusCode(200)
                Thread.sleep(2_500)
            } finally {
                mailbox.refuseRecipients(false)
            }
            eventually("chegar o aviso") { mailbox.allWith(REVIEWER_GRANTED_SUBJECT, email).firstOrNull() }
            changeRole(token, account, null, null).then().statusCode(409)
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        assertTrue(log.contains("accounts.role-granted não foi tratado"), "a recusa não chegou ao log")
        val lowerCaseLog = log.lowercase()
        listOf("select ", "insert into", "update ", "delete from").forEach { assertFalse(lowerCaseLog.contains(it), log) }
        val databaseLog = databaseLog()
        listOf(name, email, unconfirmed).forEach {
            assertFalse(log.contains(it), log)
            assertFalse(databaseLog.contains(it), databaseLog)
        }
    }

    @Test
    fun `the password that confirms a change of role stays out of the log, the history and the events`() {
        val wrong = "Errada#82kt"
        val network = newNetwork()
        val token = createAdministrator(accounts)
        val account = accounts.insertAccount("Ana", newEmail(), emailConfirmedAt = clock.instant())

        val log = logWhile {
            val broken = """{"role":"ADMINISTRATOR","lastRoleChange":null,"password":"$wrong"}"""
            changeRole(token, account, "ADMINISTRATOR", null, wrong, network).then().statusCode(422)
            sendRoleChange(token, account, broken.dropLast(1), network).then().statusCode(400)
            sendRoleChange(token, account, broken.replace("\"$wrong\"", "[\"$wrong\"]"), network).then().statusCode(400)
            changeRole(token, account, "ADMINISTRATOR", null, VALID_PASSWORD, network).then().statusCode(200)
            accounts.executeAsTheApi("ALTER TABLE accounts.role_history ADD CONSTRAINT refuse_all CHECK (false) NOT VALID")
            try {
                val last = readAccountRole(token, account).path<String>("lastRoleChange")
                changeRole(token, account, null, last, VALID_PASSWORD, network).then().statusCode(500)
            } finally {
                accounts.executeAsTheApi("ALTER TABLE accounts.role_history DROP CONSTRAINT refuse_all")
            }
        }

        assertTrue(log.contains("Falha inesperada ao atender um pedido"), "nenhuma falha chegou ao log")
        val everything = listOf(log, databaseLog()) + accounts.roleHistory() + events.everything()
        listOf(wrong, VALID_PASSWORD).forEach { password -> everything.forEach { assertFalse(it.contains(password), it) } }
    }

    /** Um "%" solto, que nenhum cliente HTTP aceita enviar. Importa só o que o servidor escreve no log. */
    private fun sendUnreadableAddress(address: String, token: String) = Socket("127.0.0.1", RestAssured.port).use {
        val request = "GET $address HTTP/1.1\r\nHost: localhost\r\nCookie: $SESSION_COOKIE=$token\r\nConnection: close\r\n\r\n"
        it.getOutputStream().write(request.toByteArray())
        val answer = it.getInputStream().readAllBytes().decodeToString()
        assertTrue(answer.startsWith("HTTP/1.1 4") || answer.startsWith("HTTP/1.1 5"), answer)
    }

    /** Sem a função da busca, a própria consulta da lista falha no banco, que escreve o erro no log dele. */
    private fun withoutTheSearchFunction(action: () -> Unit) {
        accounts.executeAsTheApi("ALTER FUNCTION common.search_text(text) RENAME TO search_text_away")
        try {
            action()
        } finally {
            accounts.executeAsTheApi("ALTER FUNCTION common.search_text_away(text) RENAME TO search_text")
        }
    }

    /** Derruba as conexões abertas e congela o banco: ele não atende mais ninguém, até ser religado. */
    private fun withTheDatabaseStopped(action: () -> Unit) {
        val docker = DockerClientFactory.instance().client()
        val container = ConfigProvider.getConfig().getValue(DATABASE_CONTAINER, String::class.java)
        dropConnections()
        docker.pauseContainerCmd(container).exec()
        try {
            action()
        } finally {
            docker.unpauseContainerCmd(container).exec()
            // Com um código qualquer, a API precisa ler a sessão no banco para responder.
            eventually("o banco voltar") { readSession("inventado").takeIf { it.statusCode == 204 } }
        }
    }

    private fun dropConnections() {
        val sql = "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'jandaira_app'"
        val docker = DockerClientFactory.instance().client()
        val container = ConfigProvider.getConfig().getValue(DATABASE_CONTAINER, String::class.java)
        val command = docker.execCreateCmd(container).withCmd("psql", "-U", "postgres", "-d", "jandaira", "-c", sql).exec()
        docker.execStartCmd(command.id).exec(ResultCallback.Adapter<Frame>()).awaitCompletion()
    }

    /** Devolve nulo se a resposta não chega a tempo: uma conexão aberta no último instante fica presa no banco parado. */
    private fun searchForAWhile(token: String, text: String): Int? {
        val address = URI("http://127.0.0.1:${RestAssured.port}/api/v1/accounts?search=${URLEncoder.encode(text, Charsets.UTF_8)}")
        val request = HttpRequest.newBuilder(address).header("Cookie", "$SESSION_COOKIE=$token")
            .timeout(Duration.ofSeconds(15)).build()
        return HttpClient.newHttpClient().use {
            try {
                it.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()
            } catch (_: HttpTimeoutException) {
                null
            }
        }
    }

    private fun databaseLog(): String = containerLog(DATABASE_CONTAINER)

    private fun containerLog(idKey: String): String = LogUtils.getOutput(
        DockerClientFactory.instance().client(),
        ConfigProvider.getConfig().getValue(idKey, String::class.java),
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
}

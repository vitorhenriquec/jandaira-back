package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.MailboxMessage
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.signIn
import jandaira.atOnce
import jandaira.events.EventsDatabase
import jandaira.events.application.Event
import jandaira.eventually
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

private const val NAME = "Élisa Que Não Vai Para a Outbox"
private const val NEW_PASSWORD = "Nuvem#82kt"

/** A hora como a mensagem a mostra, calculada aqui sem o código da aplicação. */
fun brasiliaMoment(instant: Instant): String = instant.atZone(ZoneId.of("America/Sao_Paulo")).run {
    "%02d/%02d/%d às %dh%02d (horário de Brasília)".format(dayOfMonth, monthValue, year, hour, minute)
}

/** A mensagem "Sua senha foi trocada", com o worker e o Mailpit de verdade. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PasswordChangeEmailTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    @Inject
    lateinit var handler: PasswordChangedHandler

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }
    private val email = newEmail()

    @AfterEach
    fun acceptEmailsAgain() = mailbox.refuseRecipients(false)

    @Test
    fun `E01-REQ-44, INV-4 who changes the password receives one message, with the approved text and no link`() {
        val permission = permissionOfNewAccount()
        val changedAt = clock.instant()

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)
        waitUntilHandled()

        val message = notices().single()
        assertEquals("Sua senha foi trocada", message.subject)
        assertEquals("Jandaira" to "nao-responda@jandaira.localhost", message.fromName to message.fromAddress)
        assertEquals(listOf(email), message.to)
        val approved = "A senha da sua conta foi trocada em ${brasiliaMoment(changedAt)}, e a conta foi fechada em " +
            "todos os aparelhos. Se não foi você, abra a Jandaira e toque em \"Esqueci a senha\". " +
            "Iniciativa independente, sem vínculo com o governo."
        assertEquals(approved, inOneLine(message.text))
        assertEquals("Jandaira $approved", shownIn(message.html))
        listOf("<a ", "<button", "href", "http").forEach {
            assertFalse((message.html + message.text).contains(it), "a mensagem não tem botão nem link: $it")
        }
        assertEquals(clock.instant(), request().changeNoticeSentAt)
    }

    @Test
    fun `AD-34 the event carries only the request and the account, and the outbox nothing personal`() {
        createAccount(name = NAME, email = email).then().statusCode(201)
        val code = steps.requestAndReceiveCode(email)
        val permission = steps.permissionOf(checkPasswordResetCode(email, code))

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)

        val event = changeEvents().single()
        assertEquals("accounts.password-changed", event.type)
        assertEquals(request().id.toString() to accounts.accountIdOf(email), event.itemId to event.actorId)
        listOf(event.id, event.type, event.itemId, event.actorId).forEach { assertFalse(it.contains(code), it) }
        events.everything().forEach { row ->
            listOf(NAME, email, VALID_PASSWORD, NEW_PASSWORD, permission).forEach { assertFalse(row.contains(it), row) }
        }
    }

    @Test
    fun `E01-REQ-44 a password out of the rule, or an expired permission, sends nothing`() {
        val permission = permissionOfNewAccount()

        changePasswordByCode("bola#73fim", permission).then().statusCode(422)
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))
        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(410)

        assertNothingElseIsSent(expected = 0)
    }

    @Test
    fun `E01-REQ-44 a permission already used sends no other message`() {
        val permission = permissionOfNewAccount()
        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)
        waitUntilHandled()

        changePasswordByCode("Bruxo#94kt", permission).then().statusCode(410)

        assertNothingElseIsSent(expected = 1)
    }

    @Test
    fun `E01-REQ-44 two sendings of the same change at the same time are one change and one message`() {
        val permission = permissionOfNewAccount()

        val statuses = atOnce(2) { changePasswordByCode(NEW_PASSWORD, permission).statusCode }

        assertEquals(listOf(204, 410), statuses.sorted())
        waitUntilHandled()
        assertNothingElseIsSent(expected = 1)
    }

    @Test
    fun `AD-34 the same event again, from the handler or from the outbox, sends no other message`() {
        changePasswordByCode(NEW_PASSWORD, permissionOfNewAccount()).then().statusCode(204)
        waitUntilHandled()
        val request = request().id

        // Em outra linha de execução, como o worker: na do teste, o contexto de pedido já está aberto.
        atOnce(1) { handler.handle(Event(UUID.randomUUID(), PASSWORD_CHANGED, request, request)) }
        events.markAsPending(changeEvents().single().id)
        waitUntilHandled()

        assertEquals(1, notices().size)
    }

    @Test
    fun `AD-31 if the event is not recorded, the old password stays and so do the open sessions`() {
        val permission = permissionOfNewAccount()
        val request = request().id
        val sessions = accounts.countSessionsOf(email)
        assertTrue(sessions > 0, "o cadastro abre uma sessão")

        refusingTheEventOf(request) {
            changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(500)
        }

        assertEquals(sessions, accounts.countSessionsOf(email))
        assertNull(request().usedAt)
        signIn(email, NEW_PASSWORD).then().statusCode(401)
        signIn(email, VALID_PASSWORD).then().statusCode(201)
        assertNothingElseIsSent(expected = 0)
    }

    @Test
    fun `AD-21, AD-34 with the e-mail server down the new password works, and the late message tells when it changed`() {
        val permission = permissionOfNewAccount()
        val changedAt = clock.instant()
        mailbox.refuseRecipients(true)

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)
        signIn(email, NEW_PASSWORD).then().statusCode(201)
        eventually("tentar enviar") { changeEvents().single().takeIf { it.attempts > 1 } }
        assertNull(request().changeNoticeSentAt)
        clock.advance(Duration.ofMinutes(20))
        mailbox.refuseRecipients(false)
        waitUntilHandled()

        val text = notices().single().text
        assertTrue(text.contains(brasiliaMoment(changedAt)), text)
        assertNotNull(request().changeNoticeSentAt)
    }

    private fun permissionOfNewAccount(): String {
        createAccount(name = NAME, email = email).then().statusCode(201)
        return steps.permissionFor(email)
    }

    private fun request() = steps.requestsOf(email).single()

    private fun changeEvents() = events.eventsAbout(request().id).filter { it.type == PASSWORD_CHANGED }

    private fun notices(): List<MailboxMessage> = mailbox.allWith(PASSWORD_CHANGED_SUBJECT, email)

    private fun waitUntilHandled() = eventually("tratar o evento") { changeEvents().single().handledAt }

    /** Espera duas rodadas do worker: nem evento nem mensagem além dos [expected]. */
    private fun assertNothingElseIsSent(expected: Int) {
        assertEquals(expected, changeEvents().size)
        Thread.sleep(2_500)
        assertEquals(expected, notices().size)
    }

    /** O banco recusa só o evento da troca deste pedido: os outros testes e o pedido do código seguem iguais. */
    private fun refusingTheEventOf(request: UUID, action: () -> Unit) {
        accounts.executeAsTheApi(
            "ALTER TABLE events.outbox ADD CONSTRAINT refuse_change " +
                "CHECK (item_id <> '$request' OR type <> '$PASSWORD_CHANGED') NOT VALID",
        )
        try {
            action()
        } finally {
            accounts.executeAsTheApi("ALTER TABLE events.outbox DROP CONSTRAINT refuse_change")
        }
    }

    private fun inOneLine(text: String) = text.replace(Regex("""\s+"""), " ").trim()

    /** O texto que a pessoa lê no HTML, sem as marcas. */
    private fun shownIn(html: String) =
        inOneLine(html.substringAfter("<body").substringAfter(">").replace(Regex("<[^>]*>"), " "))
}

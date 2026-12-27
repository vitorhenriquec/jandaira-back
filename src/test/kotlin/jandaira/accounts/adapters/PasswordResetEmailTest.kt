package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.application.SCHOOL_NETWORK
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.events.application.Event
import jandaira.eventually
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val INDEPENDENT = "Iniciativa independente, sem vínculo com o governo."

/** A mensagem do código e o que o banco e a outbox guardam dele, com o worker e o Mailpit de verdade. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PasswordResetEmailTest {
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
    lateinit var handler: PasswordResetCodeHandler

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }

    @Test
    fun `E01-REQ-38 the message brings the code in its own line, never in the subject, with the approved text`() {
        val email = newEmail()
        createAccount(name = "Ana Souza", email = email).then().statusCode(201)
        val code = steps.requestAndReceiveCode(email)

        val message = mailbox.resetMessages(email).single()

        assertEquals("Código para trocar sua senha", message.subject)
        assertFalse(message.subject.contains(Regex("""\d""")), message.subject)
        assertEquals("Jandaira" to "nao-responda@jandaira.localhost", message.fromName to message.fromAddress)
        assertEquals(listOf(email), message.to)
        assertTrue(Regex("""\d{6}""").matches(code), code)
        val shown = "${code.take(3)} ${code.drop(3)}"
        assertTrue(message.text.lines().any { it.trim() == shown }, message.text)
        assertTrue(message.html.contains(">$shown</p>"), message.html)
        listOf(
            "Seu código é:",
            "Ele vale por 15 minutos. Não passe este código a ninguém: a Jandaira nunca o pede por telefone ou mensagem.",
            "Se você não pediu, ignore. Sua senha continua a mesma.",
            INDEPENDENT,
        ).forEach {
            assertTrue(message.text.contains(it), "texto puro sem \"$it\": ${message.text}")
            assertTrue(message.html.contains(it), "HTML sem \"$it\": ${message.html}")
        }
        assertFalse(message.html.contains("<a "), "a mensagem do código não tem link")
    }

    @Test
    fun `AD-31 the database keeps only the HMAC of the code, bound to the e-mail, with a key of its own`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val before = accounts.passwordResetRequests().toSet()
        val code = steps.requestAndReceiveCode(email)

        val stored = steps.requestsOf(email).single()

        val codeKey = ConfigProvider.getConfig().getValue("contas.chave-hmac-codigo", String::class.java)
        assertNotNull(codeKey)
        assertArrayEquals(hmacOf(codeKey, "reset-code:$email:$code"), stored.codeHmac)
        val accountsKey = ConfigProvider.getConfig().getValue("contas.chave-hmac", String::class.java)
        assertFalse(hmacOf(accountsKey, "reset-code:$email:$code").contentEquals(stored.codeHmac))
        val rows = accounts.passwordResetRequests().filter { it !in before }
        val hex = HexFormat.of()
        val secrets = listOf(email, code, hex.formatHex(code.toByteArray()), hex.formatHex(sha256(code)), hex.formatHex(email.toByteArray()))
        rows.forEach { row -> secrets.forEach { assertFalse(row.contains(it), row) } }
        assertEquals(
            setOf(
                "id", "email_hmac", "account_id", "requested_at", "code_hmac", "sent_at", "discarded_at", "replaced_at",
                "used_at", "permission_hash", "permission_expires_at", "failed_attempts", "network_hmac",
                "change_notice_sent_at",
            ),
            accounts.columnsOf("password_reset_requests"),
        )
    }

    @Test
    fun `AD-34 the outbox carries only the id of the request, never the code nor the e-mail`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val code = steps.requestAndReceiveCode(email)
        val request = steps.requestsOf(email).single()

        val event = events.eventsAbout(request.id).single()

        assertEquals(request.id.toString(), event.itemId)
        assertEquals(request.id.toString(), event.actorId)
        assertNotNull(event.handledAt)
        listOf(event.id, event.type, event.itemId, event.actorId).forEach { field ->
            listOf(email, code, accounts.accountIdOf(email)).forEach { assertFalse(field.contains(it), field) }
        }
        assertEquals(
            setOf("id", "type", "item_id", "actor_id", "created_at", "attempts", "next_attempt_at", "handled_at"),
            events.columnsOfOutbox(),
        )
    }

    @Test
    fun `E01-REQ-38 a worker that comes back 16 minutes after the request sends nothing`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val account = AccountId(UUID.fromString(accounts.accountIdOf(email)))
        // Sem evento na outbox: só este teste entrega o pedido ao tratador, como o worker que volta depois.
        val request = requests.add(email, SCHOOL_NETWORK, account, clock.instant())
        clock.advance(Duration.ofMinutes(16))

        handler.handle(Event(UUID.randomUUID(), PASSWORD_RESET_REQUESTED, request, request))

        val stored = steps.requestsOf(email).single()
        assertEquals(clock.instant(), stored.discardedAt)
        assertNull(stored.codeHmac)
        assertNull(stored.sentAt)
        assertEquals(0, mailbox.resetMessages(email).size)
    }

    @Test
    fun `the same event handed again to the handler sends no other e-mail`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val code = steps.requestAndReceiveCode(email)
        val request = steps.requestsOf(email).single().id

        handler.handle(Event(UUID.randomUUID(), PASSWORD_RESET_REQUESTED, request, request))

        assertEquals(1, mailbox.resetMessages(email).size)
        checkPasswordResetCode(email, code).then().statusCode(204)
    }

    @Test
    fun `while the e-mail server refuses, one message goes out when it is back, with a code that is valid`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        mailbox.refuseRecipients(true)
        try {
            jandaira.accounts.requestPasswordResetCode(email).then().statusCode(202)
            val request = steps.requestsOf(email).single()
            eventually("tentar enviar") { events.eventsAbout(request.id).single().takeIf { it.attempts > 1 } }
            assertNull(steps.requestsOf(email).single().sentAt)
        } finally {
            mailbox.refuseRecipients(false)
        }

        val code = steps.receiveCode(email)

        assertEquals(1, mailbox.resetMessages(email).size)
        checkPasswordResetCode(email, code).then().statusCode(204)
    }

    private fun hmacOf(key: String, content: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key.toByteArray(), "HmacSHA256")) }
            .doFinal(content.toByteArray())

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
}

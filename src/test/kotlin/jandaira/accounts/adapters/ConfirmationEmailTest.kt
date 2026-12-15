package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.Queue
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.SendConfirmationEmail
import jandaira.accounts.application.requestAt
import jandaira.accounts.createAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.newEmail
import jandaira.eventId
import jandaira.events.EventsDatabase
import jandaira.eventually
import jandaira.logWhile
import jandaira.events.application.subjectOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.UUID

private const val INDEPENDENT = "Iniciativa independente, sem vínculo com o governo."
private const val LINK_START = "https://jandaira.localhost:8443/confirmar-email#"

/** O caminho inteiro, com serviços reais: o cadastro, a outbox, o NATS, o worker e o Mailpit. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ConfirmationEmailTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var sendConfirmationEmail: SendConfirmationEmail

    @Inject
    lateinit var consumer: NatsConfirmationEmailConsumer

    private val mailbox = Mailbox()

    @AfterEach
    fun acceptEmailsAgain() = mailbox.refuseRecipients(false)

    @Test
    fun `a sign-up sends the confirmation message, with the approved text, to Mailpit`() {
        val email = newEmail()
        createAccount(name = "Ana Souza", email = email).then().statusCode(201)

        val message = mailbox.first(email)

        assertEquals("Confirme seu e-mail na Jandaira", message.subject)
        assertEquals("Jandaira" to "nao-responda@jandaira.localhost", message.fromName to message.fromAddress)
        assertEquals(listOf(email), message.to)
        assertTrue(message.link.startsWith(LINK_START), message.link)
        listOf(
            "Olá, Ana Souza.",
            "Para poder criar aulas, confirme seu e-mail.",
            message.link,
            "O link vale por 7 dias. Se você não criou esta conta, ignore esta mensagem.",
            INDEPENDENT,
        ).forEach {
            assertTrue(message.text.contains(it), "texto puro sem \"$it\": ${message.text}")
            assertTrue(message.html.contains(it), "HTML sem \"$it\": ${message.html}")
        }
        assertTrue(message.html.contains(">Confirmar meu e-mail</a>"), "falta o botão")
        assertEquals(2, Regex("""href="${Regex.escape(message.link)}"""").findAll(message.html).count(), "botão e link escrito")
    }

    @Test
    fun `the link brings a 256-bit code after the hash, and the database keeps only its SHA-256 and deadline`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        val code = mailbox.first(email).code
        val stored = eventually("marcar o envio") { accounts.confirmationOf(email)?.takeIf { it.sentAt != null } }

        assertEquals(32, Base64.getUrlDecoder().decode(code).size)
        assertArrayEquals(sha256(code), stored.tokenHash)
        assertEquals(clock.instant(), stored.sentAt)
        assertEquals(stored.sentAt?.plus(Duration.ofDays(7)), stored.expiresAt)
        assertFalse(accounts.everythingAboutTheConfirmationOf(email).contains(code))
        assertEquals(
            setOf("account_id", "event_id", "token_hash", "sent_at", "expires_at", "used_at"),
            accounts.columnsOf("email_confirmations"),
        )
    }

    @Test
    fun `the name is escaped in the HTML`() {
        val email = newEmail()
        createAccount(name = "Ana <b>Souza</b> & Lima", email = email).then().statusCode(201)

        val message = mailbox.first(email)

        assertTrue(message.html.contains("Olá, Ana &lt;b&gt;Souza&lt;/b&gt; &amp; Lima."), message.html)
        assertFalse(message.html.contains("<b>Souza"), message.html)
        assertTrue(message.text.contains("Olá, Ana <b>Souza</b> & Lima."), message.text)
    }

    @Test
    fun `while the e-mail server refuses, the account exists, and one message goes out when it is back, 7 days from then`() {
        mailbox.refuseRecipients(true)
        val email = newEmail()
        val log = logWhile {
            createAccount(email = email).then().statusCode(201)
            val pending = eventually("tentar enviar") { accounts.confirmationOf(email) }
            assertNull(pending.sentAt)
            Thread.sleep(3_500)
        }
        assertEquals(0, mailbox.count(email))
        val waits = Regex("""nova tentativa em (\d+) s""").findAll(log).map { it.groupValues[1].toInt() }.toList()
        assertEquals(listOf(1, 2), waits.take(2), "a espera começa em 1 s e dobra: $waits")
        clock.advance(Duration.ofDays(1))
        mailbox.refuseRecipients(false)

        val code = mailbox.first(email).code
        Queue().use { it.waitUntilEmailsAreHandled() }
        assertEquals(1, mailbox.count(email))
        val sent = checkNotNull(accounts.confirmationOf(email))
        assertArrayEquals(sha256(code), sent.tokenHash, "o link enviado é o que vale")
        assertEquals(clock.instant(), sent.sentAt)
        assertEquals(clock.instant() + Duration.ofDays(7), sent.expiresAt)
    }

    @Test
    fun `the same message delivered again to the consumer sends no other e-mail`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        mailbox.first(email)
        val event = events.eventsOf(email).single()

        Queue().use { queue ->
            queue.waitUntilEmailsAreHandled()
            val stored = checkNotNull(queue.lastOn(subjectOf(CONFIRMATION_REQUESTED)))
            assertEquals(event.id, stored.eventId, "outro evento chegou depois")
            consumer.receive(queue.redeliver(stored.seq))
        }

        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `a new link replaces the previous one, which stops existing`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        val firstCode = mailbox.first(email).code
        eventually("marcar o envio") { accounts.confirmationOf(email)?.sentAt }

        val newerRequest = requestAt(System.currentTimeMillis() + 1_000)
        sendConfirmationEmail.execute(newerRequest, AccountId(UUID.fromString(accounts.accountIdOf(email))))

        val codes = mailbox.all(email).map { it.code }
        assertEquals(2, codes.size)
        assertEquals(firstCode, codes.first())
        assertEquals(0, accounts.countConfirmationsWith(sha256(firstCode)))
        assertEquals(1, accounts.countConfirmationsWith(sha256(codes.last())))
        assertEquals(newerRequest.toString(), accounts.confirmationOf(email)?.eventId)
    }

    private fun sha256(code: String) = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
}

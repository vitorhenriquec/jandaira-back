package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.changeRole
import jandaira.accounts.createAdministrator
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.events.application.Event
import jandaira.eventually
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

/** A mensagem de papel novo, com o worker e o Mailpit de verdade. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class RoleNoticeEmailTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var handler: RoleGrantedHandler

    private val mailbox = Mailbox()
    private val administrator by lazy { createAdministrator(accounts) }
    private val email = newEmail()
    private val account by lazy { accounts.insertAccount("Élisa <Nunes>", email, emailConfirmedAt = clock.instant()) }

    @Test
    fun `E01-REQ-39 who gets the role receives one message, with the approved text`() {
        val change = giveRole()

        val message = eventually("chegar o aviso") { notices().firstOrNull() }
        waitUntilHandled(change)

        assertEquals("Você agora é Revisor na Jandaira", message.subject)
        assertEquals("Jandaira" to "nao-responda@jandaira.localhost", message.fromName to message.fromAddress)
        assertEquals(listOf(email), message.to)
        assertTrue(message.text.contains("Olá, Élisa <Nunes>."), message.text)
        assertTrue(message.html.contains("Olá, Élisa &lt;Nunes&gt;."), message.html)
        listOf(
            "Sua conta recebeu o papel de Revisor.",
            "Você já pode dar parecer em aulas de que não participa.",
            "A mudança já vale.",
            "Iniciativa independente, sem vínculo com o governo.",
        ).forEach {
            assertTrue(message.text.contains(it), "texto puro sem \"$it\": ${message.text}")
            assertTrue(message.html.contains(it), "HTML sem \"$it\": ${message.html}")
        }
        assertFalse(message.html.contains("<a "), "a mensagem não tem link")
        assertEquals(1, mailbox.count(email))
        assertEquals(listOf(clock.instant()), accounts.roleNoticesOf(email))
    }

    @Test
    fun `E01-REQ-39 who becomes administrator receives the text of that role, and losing it sends nothing`() {
        val change = giveRole("ADMINISTRATOR")

        val message = eventually("chegar o aviso") { mailbox.allWith(ADMINISTRATOR_GRANTED_SUBJECT, email).firstOrNull() }
        waitUntilHandled(change)

        assertEquals("Você agora é Administrador na Jandaira", message.subject)
        listOf(
            "Sua conta recebeu o papel de Administrador.",
            "Você já pode abrir a Administração. Nessa conta, você não escreve aulas.",
            "A mudança já vale.",
            "Iniciativa independente, sem vínculo com o governo.",
        ).forEach {
            assertTrue(message.text.contains(it), "texto puro sem \"$it\": ${message.text}")
            assertTrue(message.html.contains(it), "HTML sem \"$it\": ${message.html}")
        }
        assertFalse((message.text + message.html).contains("Revisor"), message.text)

        changeRole(administrator, account, null, "$change", VALID_PASSWORD).then().statusCode(200)
        Thread.sleep(2_500)
        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `the same event again, from the handler or from the outbox, sends no other message`() {
        val change = giveRole()
        waitUntilHandled(change)

        handler.handle(Event(UUID.randomUUID(), ROLE_GRANTED, change, change))
        events.markAsPending(events.eventsAbout(change).single().id)
        waitUntilHandled(change)

        assertEquals(1, notices().size)
    }

    @Test
    fun `who loses the role receives nothing`() {
        val change = giveRole()
        waitUntilHandled(change)

        changeRole(administrator, account, null, "$change").then().statusCode(200)
        Thread.sleep(2_500)

        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `while the e-mail server refuses, the role already counts, and one message goes out when it is back`() {
        administrator
        mailbox.refuseRecipients(true)
        val change = try {
            giveRole().also { change ->
                eventually("tentar enviar") { events.eventsAbout(change).single().takeIf { it.attempts > 1 } }
                assertEquals("REVIEWER", accounts.roleOf(email))
                assertTrue(accounts.roleNoticesOf(email).isEmpty())
            }
        } finally {
            mailbox.refuseRecipients(false)
        }

        waitUntilHandled(change)
        assertEquals(1, notices().size)
    }

    private fun giveRole(role: String = "REVIEWER"): UUID {
        val given = changeRole(administrator, account, role, null, VALID_PASSWORD).then().statusCode(200)
        return UUID.fromString(given.extract().path("lastRoleChange"))
    }

    private fun notices() = mailbox.allWith(REVIEWER_GRANTED_SUBJECT, email)

    private fun waitUntilHandled(change: UUID) =
        eventually("tratar o evento") { events.eventsAbout(change).single().handledAt }
}

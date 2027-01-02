package jandaira.events.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.eventually
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A outbox até o Mailpit, pelo worker, com serviços reais. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class EventWorkerTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    private val mailbox = Mailbox()

    @AfterEach
    fun acceptEmailsAgain() = mailbox.refuseRecipients(false)

    @Test
    fun `a sign-up records one event with only the type, the account and who asked, and the worker handles it once`() {
        val email = newEmail()
        createAccount(name = "Ana Que Não Vai Para a Outbox", email = email).then().statusCode(201)
        val account = accounts.accountIdOf(email)

        val event = events.eventsOf(email).single()
        assertEquals("accounts.confirmation-requested", event.type)
        assertEquals(account to account, event.itemId to event.actorId)
        assertEquals(
            setOf("id", "type", "item_id", "actor_id", "created_at", "attempts", "next_attempt_at", "handled_at"),
            events.columnsOfOutbox(),
        )

        mailbox.first(email)
        val handled = eventually("o worker marcar o evento") { events.eventsOf(email).single().takeIf { it.handledAt != null } }
        assertEquals(1, handled.attempts)
        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `while the e-mail server refuses, the event waits longer after each attempt, and goes out once when it is back`() {
        mailbox.refuseRecipients(true)
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        val waiting = eventually("tentar duas vezes") { events.eventsOf(email).single().takeIf { it.attempts >= 2 } }
        assertNull(waiting.handledAt)
        assertTrue(waiting.nextAttemptAt > events.now(), "a próxima tentativa já venceu: ${waiting.nextAttemptAt}")
        assertEquals(0, mailbox.count(email))

        mailbox.refuseRecipients(false)
        mailbox.first(email)
        eventually("o worker marcar o evento") { events.eventsOf(email).single().handledAt }
        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `an event handled twice sends one e-mail`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        mailbox.first(email)
        val event = eventually("o worker marcar o evento") { events.eventsOf(email).single().takeIf { it.handledAt != null } }

        events.markAsPending(event.id)
        val again = eventually("o worker tratar de novo") { events.eventsOf(email).single().takeIf { it.handledAt != null } }

        assertEquals(2, again.attempts)
        assertEquals(1, mailbox.count(email))
    }
}

package jandaira.events.adapters

import io.nats.client.api.AckPolicy
import io.nats.client.api.DeliverPolicy
import io.nats.client.api.StorageType
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.Queue
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.eventId
import jandaira.events.EventsDatabase
import jandaira.events.application.subjectOf
import jandaira.eventually
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.Duration

private const val CONFIRMATION_SUBJECT = "jandaira.accounts.confirmation-requested"

/** A outbox até o NATS, com serviços reais. O NATS é pausado em um teste, como se tivesse caído. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class OutboxRelayTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    private val queue = Queue()
    private val mailbox = Mailbox()

    @AfterEach
    fun closeQueue() = queue.close()

    @Test
    fun `one stream keeps every event on disk for 14 days`() {
        val configuration = queue.stream().configuration

        assertEquals("JANDAIRA", configuration.name)
        assertEquals(listOf("jandaira.>"), configuration.subjects)
        assertEquals(StorageType.File, configuration.storageType)
        assertEquals(Duration.ofDays(14), configuration.maxAge)
    }

    @Test
    fun `the e-mail consumer is durable, confirms each message, reads from the start and never gives up`() {
        val configuration = queue.emailConsumer().consumerConfiguration

        assertEquals("accounts-email", configuration.durable)
        assertEquals(CONFIRMATION_SUBJECT, configuration.filterSubject)
        assertEquals(AckPolicy.Explicit, configuration.ackPolicy)
        assertEquals(DeliverPolicy.All, configuration.deliverPolicy)
        assertEquals(-1L, configuration.maxDeliver)
        val mailerTimeout = ConfigProvider.getConfig().getValue("quarkus.mailer.timeout", Duration::class.java)
        assertTrue(checkNotNull(configuration.ackWait) > mailerTimeout, "o NATS reentregaria enquanto o envio ainda espera o SMTP")
    }

    @Test
    fun `a sign-up records one event with only the type, the account and who asked, and the worker publishes it with its id`() {
        val name = "Ana Que Não Vai Para a Fila"
        val email = newEmail()
        createAccount(name = name, email = email).then().statusCode(201)
        val account = accounts.accountIdOf(email)

        val event = events.eventsOf(email).single()
        assertEquals("accounts.confirmation-requested", event.type)
        assertEquals(account to account, event.itemId to event.actorId)
        assertEquals(setOf("id", "type", "item_id", "actor_id", "created_at", "published_at"), events.columnsOfOutbox())

        eventually("o worker publicar o evento") { events.eventsOf(email).single().publishedAt }
        val stored = checkNotNull(queue.lastOn(CONFIRMATION_SUBJECT))
        assertEquals(event.id, stored.eventId)
        val data = checkNotNull(stored.data)
        val body = ObjectMapper().readTree(data)
        assertEquals(setOf("type", "itemId", "actorId"), body.propertyNames().toSet())
        assertEquals(listOf(event.type, account, account), listOf("type", "itemId", "actorId").map { body.path(it).asString() })
        listOf(name, email).forEach { assertFalse(String(data).contains(it)) }
    }

    @Test
    fun `with NATS out, the API still creates accounts and is ready, and the message goes out once when NATS is back`() {
        queue.pause()
        val email = newEmail()
        try {
            createAccount(email = email).then().statusCode(201)
            given().get("/q/health/ready").then().statusCode(200)
            Thread.sleep(3_000)
            assertNull(events.eventsOf(email).single().publishedAt, "sem confirmação do JetStream, o evento fica pendente")
        } finally {
            queue.resume()
        }

        eventually("o worker publicar o evento") { events.eventsOf(email).single().publishedAt }
        mailbox.first(email)
        queue.waitUntilEmailsAreHandled()
        assertEquals(1, mailbox.count(email))
    }

    @Test
    fun `an event published twice reaches the stream and the mailbox once`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)
        mailbox.first(email)
        val event = events.eventsOf(email).single()
        queue.waitUntilEmailsAreHandled()
        val storedBefore = queue.stream().streamState.msgCount

        events.markAsPending(event.id)
        eventually("o worker publicar o evento de novo") { events.eventsOf(email).single().publishedAt }

        queue.waitUntilEmailsAreHandled()
        assertEquals(storedBefore, queue.stream().streamState.msgCount, "o JetStream descarta a cópia pelo Nats-Msg-Id")
        assertEquals(1, mailbox.count(email))
    }
}

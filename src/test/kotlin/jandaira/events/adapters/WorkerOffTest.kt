package jandaira.events.adapters

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.QuarkusTestProfile.TestResourceEntry
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** A aplicação como API, sem o modo worker. Sobe serviços próprios. */
class ApiOnly : QuarkusTestProfile {
    override fun getConfigOverrides() = mapOf("jandaira.worker.enabled" to "false")

    override fun testResources() = listOf(TestResourceEntry(ServicesTestResource::class.java))
}

@QuarkusTest
@TestProfile(ApiOnly::class)
class WorkerOffTest {
    @Inject
    lateinit var events: EventsDatabase

    @Test
    fun `the API records the event and never handles it`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        Thread.sleep(4_000)

        val event = events.eventsOf(email).single()
        assertNull(event.handledAt, "só o worker trata a outbox")
        assertEquals(0, event.attempts)
        assertEquals(0, Mailbox().count(email))
    }
}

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
import jandaira.worker.EXPIRED_AT_START
import jandaira.worker.ExpiredData
import jandaira.worker.MIGRATIONS_WITH_EXPIRED_DATA
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * A aplicação como API, sem o modo worker. Sobe serviços próprios. Já há linhas vencidas quando ela liga, e a limpeza
 * rodaria a cada segundo, se rodasse.
 */
class ApiOnly : QuarkusTestProfile {
    override fun getConfigOverrides() = mapOf(
        "jandaira.worker.enabled" to "false",
        "jandaira.worker.cleanup-every" to "1s",
        "quarkus.flyway.locations" to MIGRATIONS_WITH_EXPIRED_DATA,
    )

    override fun testResources() = listOf(TestResourceEntry(ServicesTestResource::class.java))
}

@QuarkusTest
@TestProfile(ApiOnly::class)
class WorkerOffTest {
    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var expiredData: ExpiredData

    @Test
    fun `AD-34 the API never deletes what expired`() {
        Thread.sleep(3_000)

        assertEquals(EXPIRED_AT_START, expiredData.countFromStart())
    }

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

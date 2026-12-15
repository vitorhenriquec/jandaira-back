package jandaira.events.adapters

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.QuarkusTestProfile.TestResourceEntry
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.QUEUE_MONITORING_ADDRESS
import jandaira.ServicesTestResource
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.net.URI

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
    fun `the API records the event and never publishes it nor connects to NATS`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        Thread.sleep(4_000)

        assertNull(events.eventsOf(email).single().publishedAt, "só o worker publica a outbox")
        val monitoring = ConfigProvider.getConfig().getValue(QUEUE_MONITORING_ADDRESS, String::class.java)
        val connections = ObjectMapper().readTree(URI("$monitoring/connz").toURL().readText()).path("connections")
        val names = connections.values().map { it.path("name").asString() }
        assertFalse("jandaira-worker" in names, "a API abriu conexão com o NATS: $names")
    }
}

package jandaira.worker

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jandaira.ServicesTestResource
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class CleanupIntervalTest {
    @ConfigProperty(name = "jandaira.worker.cleanup-every")
    lateinit var interval: String

    @Test
    fun `AD-34 without another choice, the cleanup runs every hour`() {
        assertEquals("1h", interval)
    }
}

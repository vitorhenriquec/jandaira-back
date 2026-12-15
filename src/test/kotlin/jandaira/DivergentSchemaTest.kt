package jandaira

import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.QuarkusTestProfile.TestResourceEntry
import io.quarkus.test.junit.TestProfile
import io.quarkus.test.junit.main.Launch
import io.quarkus.test.junit.main.LaunchResult
import io.quarkus.test.junit.main.QuarkusMainTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Uma migração só de teste renomeia uma coluna que `SessionEntity` mapeia. Sobe serviços próprios. */
class DivergentSchema : QuarkusTestProfile {
    override fun getConfigOverrides() = mapOf("quarkus.flyway.locations" to "db/migration,db/divergent")

    override fun testResources() = listOf(TestResourceEntry(ServicesTestResource::class.java))
}

@QuarkusMainTest
@TestProfile(DivergentSchema::class)
class DivergentSchemaTest {
    @Test
    @Launch(exitCode = 1)
    fun `the API does not start when a table differs from its entity, and says which column`(result: LaunchResult) {
        val output = result.output + result.errorOutput
        // A mensagem do Hibernate, e não só o nome da coluna, que também está no SQL da migração.
        assertTrue(output.contains("missing column [account_id]"), output)
    }
}

package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import jakarta.inject.Inject
import org.eclipse.microprofile.config.ConfigProvider
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.sql.DataSource

/** Usa serviços reais, que `ServicesTestResource` sobe em containers. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ServiceConnectionsTest {
    @Inject
    lateinit var database: DataSource

    @Test
    fun `OpenBao delivers the passwords`() {
        val source = ConfigProvider.getConfig().getConfigValue("banco.senha").sourceName
        assertTrue(source.contains("vault", ignoreCase = true), "a senha veio de: $source")
    }

    @Test
    fun `PostgreSQL has the schema of each module`() {
        val schemas = mutableSetOf<String>()
        database.connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT nspname FROM pg_namespace WHERE nspowner = current_user::regrole").use {
                    while (it.next()) schemas += it.getString(1)
                }
            }
        }
        assertTrue(schemas.containsAll(MODULES), "esquemas encontrados: $schemas")
    }

    @Test
    fun `only the database decides whether the application is ready`() {
        given().get("/q/health/ready").then().statusCode(200)
            .body("status", equalTo("UP"))
            .body("checks.name", equalTo(listOf("Database connections health check")))
    }
}

package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import jakarta.inject.Inject
import org.eclipse.microprofile.config.ConfigProvider
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch._types.Refresh
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import java.util.UUID
import javax.sql.DataSource

/** Usa serviços reais, que `ServicesTestResource` sobe em containers. Cada teste apaga o que criou. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ServiceConnectionsTest {
    @Inject
    lateinit var database: DataSource

    @Inject
    lateinit var fileStorage: S3Client

    @Inject
    lateinit var searchClient: OpenSearchClient

    private val testName = "teste-${UUID.randomUUID()}"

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
    fun `RustFS writes and reads a file`() {
        fileStorage.createBucket { it.bucket(testName) }
        try {
            fileStorage.putObject({ it.bucket(testName).key("a.txt") }, RequestBody.fromString("colmeia"))
            assertEquals("quebrado de propósito", fileStorage.getObjectAsBytes { it.bucket(testName).key("a.txt") }.asUtf8String())
        } finally {
            fileStorage.deleteObject { it.bucket(testName).key("a.txt") }
            fileStorage.deleteBucket { it.bucket(testName) }
        }
    }

    @Test
    fun `OpenSearch writes and finds a document`() {
        try {
            searchClient.index<Map<String, String>> {
                it.index(testName).id("1").document(mapOf("title" to "colmeia")).refresh(Refresh.True)
            }
            val found = searchClient.search({ it.index(testName).q("title:colmeia") }, Map::class.java)
            assertEquals(1, found.hits().hits().size)
        } finally {
            searchClient.indices().delete { it.index(testName).ignoreUnavailable(true) }
        }
    }

    @Test
    fun `only the database decides whether the application is ready`() {
        given().get("/q/health/ready").then().statusCode(200)
            .body("status", equalTo("UP"))
            .body("checks.name", equalTo(listOf("Database connections health check")))
    }
}

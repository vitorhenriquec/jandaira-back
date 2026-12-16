package jandaira

import com.github.dockerjava.api.async.ResultCallback
import com.github.dockerjava.api.model.Frame
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import org.eclipse.microprofile.config.ConfigProvider
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.testcontainers.DockerClientFactory
import java.sql.DriverManager

/** A V7 num banco que já tem contas: cada conta existente recebe `updated_at`, e o gatilho fica ligado. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AccountTimestampsMigrationTest {
    private val config = ConfigProvider.getConfig()
    private val database = "migration_v7"
    private val url = config.getValue("quarkus.datasource.jdbc.url", String::class.java)
        .replaceAfterLast('/', database)
    private val user = config.getValue("quarkus.datasource.username", String::class.java)
    private val password = config.getValue("banco.senha", String::class.java)

    @Test
    fun `accounts created before V7 get updated_at`() {
        createEmptyDatabase()
        migrateTo("6")
        execute(
            """
            INSERT INTO accounts.accounts (name, email, password_hash)
            VALUES ('Ana', 'ana@exemplo.com', 'x'), ('Bia', 'bia@exemplo.com', 'y')
            """,
        )

        migrateTo("7")

        val accountsAndStamped =
            "SELECT count(*), count(*) FILTER (WHERE updated_at >= created_at) FROM accounts.accounts"
        assertEquals(listOf(2, 2), queryInts(accountsAndStamped))
        val trigger = """
            SELECT count(*) FROM pg_trigger
            WHERE tgname = 'accounts_set_updated_at' AND tgrelid = 'accounts.accounts'::regclass
            """
        assertEquals(listOf(1), queryInts(trigger))
    }

    private fun migrateTo(version: String) {
        Flyway.configure()
            .dataSource(url, user, password)
            .locations("classpath:db/migration")
            .schemas("migrations")
            .target(version)
            .load()
            .migrate()
    }

    /** O usuário da aplicação não cria bancos; o superusuário cria, por dentro do container. */
    private fun createEmptyDatabase() {
        psql("DROP DATABASE IF EXISTS $database")
        psql("CREATE DATABASE $database OWNER $user")
    }

    private fun psql(sql: String) {
        val docker = DockerClientFactory.instance().client()
        val container = config.getValue(DATABASE_CONTAINER, String::class.java)
        val exec = docker.execCreateCmd(container)
            .withCmd("psql", "-U", "postgres", "-v", "ON_ERROR_STOP=1", "-c", sql)
            .withAttachStdout(true).withAttachStderr(true).exec()
        val output = StringBuilder()
        docker.execStartCmd(exec.id).exec(object : ResultCallback.Adapter<Frame>() {
            override fun onNext(frame: Frame) {
                output.append(String(frame.payload))
            }
        }).awaitCompletion()
        val exitCode = docker.inspectExecCmd(exec.id).exec().exitCodeLong
        check(exitCode == 0L) { "o psql recusou \"$sql\": $output" }
    }

    private fun execute(sql: String) = DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { it.execute(sql) }
    }

    private fun queryInts(sql: String): List<Int> = DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows ->
                rows.next()
                (1..rows.metaData.columnCount).map { rows.getInt(it) }
            }
        }
    }
}

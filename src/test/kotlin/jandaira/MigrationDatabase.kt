package jandaira

import com.github.dockerjava.api.async.ResultCallback
import com.github.dockerjava.api.model.Frame
import org.eclipse.microprofile.config.ConfigProvider
import org.flywaydb.core.Flyway
import org.testcontainers.DockerClientFactory
import java.sql.DriverManager

/** Um banco só para um teste de migração, ao lado do da aplicação, que o Flyway leva até a versão pedida. */
class MigrationDatabase(private val name: String) {
    private val config = ConfigProvider.getConfig()
    private val url = config.getValue("quarkus.datasource.jdbc.url", String::class.java)
        .replaceAfterLast('/', name)
    private val user = config.getValue("quarkus.datasource.username", String::class.java)
    private val password = config.getValue("banco.senha", String::class.java)

    fun migrateTo(version: String) {
        Flyway.configure()
            .dataSource(url, user, password)
            .locations("classpath:db/migration")
            .schemas("migrations")
            .target(version)
            .load()
            .migrate()
    }

    /** O usuário da aplicação não cria bancos; o superusuário cria, por dentro do container. */
    fun createEmpty() {
        psql("DROP DATABASE IF EXISTS $name")
        psql("CREATE DATABASE $name OWNER $user")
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

    fun execute(sql: String) = DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { it.execute(sql) }
    }

    fun queryInts(sql: String): List<Int> = DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows ->
                rows.next()
                (1..rows.metaData.columnCount).map { rows.getInt(it) }
            }
        }
    }
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.FailedSignIns
import jandaira.accounts.domain.ClientNetwork
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.nio.ByteBuffer
import java.sql.PreparedStatement
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.sql.DataSource

private const val HMAC_ALGORITHM = "HmacSHA256"

private const val LOCK = "SELECT pg_advisory_xact_lock(?)"
private const val INSERT_FAILURE =
    "INSERT INTO accounts.failed_sign_ins (email_hmac, network_hmac, failed_at) VALUES (?, ?, ?)"
private const val FORGET_EMAIL = "UPDATE accounts.failed_sign_ins SET email_hmac = NULL WHERE email_hmac = ?"
private const val LATEST_OF_NETWORK =
    "SELECT failed_at FROM accounts.failed_sign_ins WHERE network_hmac = ? ORDER BY failed_at DESC LIMIT ?"
private const val LATEST_OF_EMAIL = """
    SELECT failed_at FROM accounts.failed_sign_ins
    WHERE email_hmac = ? AND network_hmac = ? ORDER BY failed_at DESC LIMIT ?
"""

/** Com HMAC, e não só um resumo: sem a chave, ninguém descobre e-mails nem endereços testando um por um. */
@ApplicationScoped
class JdbcFailedSignIns(
    private val dataSource: DataSource,
    @ConfigProperty(name = "contas.chave-hmac") key: String,
) : FailedSignIns {
    private val secretKey = SecretKeySpec(key.toByteArray(), HMAC_ALGORITHM)

    // Sempre a rede antes do e-mail: em ordens diferentes, dois pedidos poderiam esperar um pelo outro para sempre.
    override fun lockUntilCommit(email: String, network: ClientNetwork) =
        listOf(hmacOf(network), hmacOf(email)).forEach { hmac ->
            execute(LOCK) { setLong(1, ByteBuffer.wrap(hmac).getLong()) }
        }

    override fun latestOf(network: ClientNetwork, count: Int) = readMoments(LATEST_OF_NETWORK) {
        setBytes(1, hmacOf(network))
        setInt(2, count)
    }

    override fun latestOf(email: String, network: ClientNetwork, count: Int) = readMoments(LATEST_OF_EMAIL) {
        setBytes(1, hmacOf(email))
        setBytes(2, hmacOf(network))
        setInt(3, count)
    }

    override fun add(email: String, network: ClientNetwork, at: Instant) = execute(INSERT_FAILURE) {
        setBytes(1, hmacOf(email))
        setBytes(2, hmacOf(network))
        setObject(3, at.atOffset(ZoneOffset.UTC))
    }

    override fun forget(email: String) = execute(FORGET_EMAIL) { setBytes(1, hmacOf(email)) }

    private fun execute(sql: String, fill: PreparedStatement.() -> Unit) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.fill()
                statement.execute()
            }
        }
    }

    private fun readMoments(sql: String, fill: PreparedStatement.() -> Unit): List<Instant> =
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.fill()
                statement.executeQuery().use { rows ->
                    buildList { while (rows.next()) add(rows.getObject(1, OffsetDateTime::class.java).toInstant()) }
                }
            }
        }

    // O prefixo impede que um e-mail e uma rede com os mesmos bytes tenham o mesmo HMAC.
    private fun hmacOf(email: String) = hmac("email:", email.toByteArray())

    private fun hmacOf(network: ClientNetwork) = hmac("network:", network.prefix)

    private fun hmac(prefix: String, content: ByteArray): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).apply { init(secretKey) }.doFinal(prefix.toByteArray() + content)
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Sessions
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionTokenHash
import java.sql.ResultSet
import java.util.UUID
import javax.sql.DataSource

private const val INSERT_SESSION = "INSERT INTO accounts.sessions (token_hash, account_id) VALUES (?, ?)"
private const val DELETE_SESSION = "DELETE FROM accounts.sessions WHERE token_hash = ?"
private const val SELECT_SESSION = """
    SELECT account.id, account.name FROM accounts.sessions session
    JOIN accounts.accounts account ON account.id = session.account_id
    WHERE session.token_hash = ?
"""

@ApplicationScoped
class JdbcSessions(private val dataSource: DataSource) : Sessions {
    override fun open(account: AccountId, tokenHash: SessionTokenHash) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(INSERT_SESSION).use { statement ->
                statement.setBytes(1, tokenHash.bytes)
                statement.setObject(2, account.value)
                statement.executeUpdate()
            }
        }
    }

    override fun find(tokenHash: SessionTokenHash): Session? =
        dataSource.connection.use { connection ->
            connection.prepareStatement(SELECT_SESSION).use { statement ->
                statement.setBytes(1, tokenHash.bytes)
                statement.executeQuery().use { rows -> if (rows.next()) readSession(rows) else null }
            }
        }

    private fun readSession(rows: ResultSet) =
        Session(AccountId(rows.getObject("id", UUID::class.java)), rows.getString("name"))

    override fun close(tokenHash: SessionTokenHash) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(DELETE_SESSION).use { statement ->
                statement.setBytes(1, tokenHash.bytes)
                statement.executeUpdate()
            }
        }
    }
}

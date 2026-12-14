package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import java.util.UUID
import javax.sql.DataSource

// Com ON CONFLICT, o e-mail repetido não vira erro do banco, que o escreveria no log.
private const val INSERT_ACCOUNT = """
    INSERT INTO accounts.accounts (name, email, password_hash) VALUES (?, ?, ?)
    ON CONFLICT (email) DO NOTHING RETURNING id
"""

@ApplicationScoped
class JdbcAccounts(private val dataSource: DataSource) : Accounts {
    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? =
        dataSource.connection.use { connection ->
            connection.prepareStatement(INSERT_ACCOUNT).use { statement ->
                statement.setString(1, name.value)
                statement.setString(2, email.value)
                statement.setString(3, passwordHash.encoded)
                statement.executeQuery().use { rows ->
                    if (rows.next()) AccountId(rows.getObject(1, UUID::class.java)) else null
                }
            }
        }
}

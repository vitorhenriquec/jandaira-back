package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import java.sql.ResultSet
import java.util.UUID
import javax.sql.DataSource

// Com ON CONFLICT, o e-mail repetido não vira erro do banco, que o escreveria no log.
private const val INSERT_ACCOUNT = """
    INSERT INTO accounts.accounts (name, email, password_hash) VALUES (?, ?, ?)
    ON CONFLICT (email) DO NOTHING RETURNING id
"""
private const val SELECT_ACCOUNT = "SELECT id, name, password_hash FROM accounts.accounts WHERE email = ?"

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

    override fun findByEmail(email: Email): Account? =
        dataSource.connection.use { connection ->
            connection.prepareStatement(SELECT_ACCOUNT).use { statement ->
                statement.setString(1, email.value)
                statement.executeQuery().use { rows -> if (rows.next()) readAccount(rows) else null }
            }
        }

    private fun readAccount(rows: ResultSet) = Account(
        AccountId(rows.getObject("id", UUID::class.java)),
        rows.getString("name"),
        PasswordHash(rows.getString("password_hash")),
    )
}

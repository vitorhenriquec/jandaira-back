package jandaira.accounts

import jakarta.enterprise.context.ApplicationScoped
import java.sql.ResultSet
import javax.sql.DataSource

/** Alcança direto nas tabelas o que a API ainda não conta nem faz, para os testes. */
@ApplicationScoped
class AccountsDatabase(private val dataSource: DataSource) {
    fun countAccounts() = query("SELECT count(*) FROM accounts.accounts") { it.getInt(1) }.single()

    fun countSessions() = query("SELECT count(*) FROM accounts.sessions") { it.getInt(1) }.single()

    fun countSessionsOf(email: String) = query(
        """
        SELECT count(*) FROM accounts.sessions s
        JOIN accounts.accounts a ON a.id = s.account_id WHERE a.email = ?
        """,
        email,
    ) { it.getInt(1) }.single()

    /** Abre outra sessão da conta, como se a pessoa tivesse entrado em outro aparelho. */
    fun openAnotherSession(email: String, tokenHash: ByteArray) = dataSource.connection.use { connection ->
        connection.prepareStatement(
            "INSERT INTO accounts.sessions (token_hash, account_id) SELECT ?, id FROM accounts.accounts WHERE email = ?",
        ).use { statement ->
            statement.setBytes(1, tokenHash)
            statement.setString(2, email)
            statement.executeUpdate()
        }
    }

    fun passwordHashOf(email: String) =
        query("SELECT password_hash FROM accounts.accounts WHERE email = ?", email) { it.getString(1) }.single()

    /** Tudo o que o banco sabe da conta e das sessões dela, em um só texto. */
    fun everythingAbout(email: String) = query(
        """
        SELECT a::text || ' ' || coalesce(string_agg(s::text, ' '), '')
        FROM accounts.accounts a LEFT JOIN accounts.sessions s ON s.account_id = a.id
        WHERE a.email = ? GROUP BY a.id
        """,
        email,
    ) { it.getString(1) }.single()

    fun columnsOf(table: String) = query(
        "SELECT column_name FROM information_schema.columns WHERE table_schema = 'accounts' AND table_name = ?",
        table,
    ) { it.getString(1) }.toSet()

    private fun <T> query(sql: String, vararg parameters: String, read: (ResultSet) -> T): List<T> =
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
            }
        }
}

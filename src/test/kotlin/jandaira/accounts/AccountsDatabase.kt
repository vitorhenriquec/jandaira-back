package jandaira.accounts

import jakarta.enterprise.context.ApplicationScoped
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import javax.sql.DataSource

/** O link de confirmação de uma conta, como está no banco. */
class ConfirmationRow(
    val eventId: String,
    val tokenHash: ByteArray,
    val sentAt: Instant?,
    val expiresAt: Instant?,
    val usedAt: Instant?,
)

/** Uma linha do histórico de papéis, como está no banco. */
class RoleHistoryRow(
    val id: String,
    val roleBefore: String?,
    val roleAfter: String?,
    val changedAt: Instant,
    val changedBy: String?,
    val changedBySystem: String?,
)

/** Um pedido de código de troca de senha, como está no banco. */
class PasswordResetRow(
    val id: UUID,
    val accountId: String?,
    val codeHmac: ByteArray?,
    val sentAt: Instant?,
    val discardedAt: Instant?,
    val replacedAt: Instant?,
    val usedAt: Instant?,
    val failedAttempts: Int,
    val networkHmac: ByteArray?,
    val changeNoticeSentAt: Instant?,
)

/** Os carimbos de tempo de uma conta, como estão no banco. */
class AccountTimestamps(val createdAt: Instant, val updatedAt: Instant)

/** Alcança direto nas tabelas o que a API não conta, para os testes. */
@ApplicationScoped
class AccountsDatabase(private val dataSource: DataSource) {
    fun countAccounts() = query("SELECT count(*) FROM accounts.accounts") { it.getInt(1) }.single()

    fun countAccountsWith(email: String) =
        query("SELECT count(*) FROM accounts.accounts WHERE email = ?", email) { it.getInt(1) }.single()

    fun countSessions() = query("SELECT count(*) FROM accounts.sessions") { it.getInt(1) }.single()

    fun countSessionsOf(email: String) = query(
        """
        SELECT count(*) FROM accounts.sessions s
        JOIN accounts.accounts a ON a.id = s.account_id WHERE a.email = ?
        """,
        email,
    ) { it.getInt(1) }.single()

    fun passwordHashOf(email: String) =
        query("SELECT password_hash FROM accounts.accounts WHERE email = ?", email) { it.getString(1) }.single()

    /** Quantas senhas erradas seguidas a conta do e-mail tem. */
    fun failedPasswordChecksOf(email: String) = query(
        "SELECT failed_password_checks FROM accounts.accounts WHERE email = ?",
        email,
    ) { it.getInt(1) }.single()

    /** Tudo o que o banco sabe da conta e das sessões dela, em um só texto. */
    fun everythingAbout(email: String) = query(
        """
        SELECT a::text || ' ' || coalesce(string_agg(s::text, ' '), '')
        FROM accounts.accounts a LEFT JOIN accounts.sessions s ON s.account_id = a.id
        WHERE a.email = ? GROUP BY a.id
        """,
        email,
    ) { it.getString(1) }.single()

    /** Todas as entradas erradas, como texto. */
    fun failedSignIns() = query("SELECT f::text FROM accounts.failed_sign_ins f") { it.getString(1) }

    /** Todos os cadastros contados, como texto. */
    fun countedSignUps() = query("SELECT c::text FROM accounts.counted_sign_ups c") { it.getString(1) }

    /** Todas as mensagens de confirmação pedidas, como texto. */
    fun confirmationRequests() = query("SELECT r::text FROM accounts.confirmation_requests r") { it.getString(1) }

    fun accountIdOf(email: String) =
        query("SELECT id FROM accounts.accounts WHERE email = ?", email) { it.getString(1) }.single()

    /** O link de confirmação da conta do e-mail, ou nulo. */
    fun confirmationOf(email: String) = query(
        """
        SELECT c.event_id, c.token_hash, c.sent_at, c.expires_at, c.used_at FROM accounts.email_confirmations c
        JOIN accounts.accounts a ON a.id = c.account_id WHERE a.email = ?
        """,
        email,
    ) {
        ConfirmationRow(
            it.getString(1), it.getBytes(2), it.getTimestamp(3)?.toInstant(), it.getTimestamp(4)?.toInstant(),
            it.getTimestamp(5)?.toInstant(),
        )
    }.singleOrNull()

    /** Quando a conta do e-mail confirmou o e-mail, ou nulo. */
    fun emailConfirmedAtOf(email: String): Instant? = query(
        "SELECT email_confirmed_at FROM accounts.accounts WHERE email = ?",
        email,
    ) { it.getTimestamp(1)?.toInstant() }.single()

    /** Quantas contas têm um link com este resumo. */
    fun countConfirmationsWith(tokenHash: ByteArray): Int =
        dataSource.connection.use { connection ->
            connection.prepareStatement("SELECT count(*) FROM accounts.email_confirmations WHERE token_hash = ?").use {
                it.setBytes(1, tokenHash)
                it.executeQuery().use { rows -> rows.next(); rows.getInt(1) }
            }
        }

    /** Tudo o que o banco sabe do link de confirmação da conta, em um só texto. */
    fun everythingAboutTheConfirmationOf(email: String) = query(
        """
        SELECT c::text FROM accounts.email_confirmations c
        JOIN accounts.accounts a ON a.id = c.account_id WHERE a.email = ?
        """,
        email,
    ) { it.getString(1) }.single()

    /** Todos os pedidos de código de troca de senha, como texto. */
    fun passwordResetRequests() = query("SELECT r::text FROM accounts.password_reset_requests r") { it.getString(1) }

    /** Os pedidos de código do e-mail, pelo HMAC dele, do mais velho para o mais novo. */
    fun passwordResetRequestsOf(emailHmac: ByteArray): List<PasswordResetRow> =
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                """
                SELECT id, account_id, code_hmac, sent_at, discarded_at, replaced_at, used_at, failed_attempts, network_hmac,
                       change_notice_sent_at
                FROM accounts.password_reset_requests WHERE email_hmac = ? ORDER BY id
                """,
            ).use { statement ->
                statement.setBytes(1, emailHmac)
                statement.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) {
                            add(
                                PasswordResetRow(
                                    rows.getObject(1, UUID::class.java), rows.getString(2), rows.getBytes(3),
                                    rows.getTimestamp(4)?.toInstant(), rows.getTimestamp(5)?.toInstant(),
                                    rows.getTimestamp(6)?.toInstant(), rows.getTimestamp(7)?.toInstant(),
                                    rows.getInt(8), rows.getBytes(9), rows.getTimestamp(10)?.toInstant(),
                                ),
                            )
                        }
                    }
                }
            }
        }

    fun columnsOf(table: String) = query(
        "SELECT column_name FROM information_schema.columns WHERE table_schema = 'accounts' AND table_name = ?",
        table,
    ) { it.getString(1) }.toSet()

    /** O tipo da coluna de `accounts.accounts` e se ela aceita nulo, como `timestamp with time zone NO`. */
    fun accountColumnType(column: String) = query(
        """
        SELECT data_type || ' ' || is_nullable FROM information_schema.columns
        WHERE table_schema = 'accounts' AND table_name = 'accounts' AND column_name = ?
        """,
        column,
    ) { it.getString(1) }.single()

    fun timestampsOf(email: String) = query(
        "SELECT created_at, updated_at FROM accounts.accounts WHERE email = ?",
        email,
    ) { AccountTimestamps(it.getTimestamp(1).toInstant(), it.getTimestamp(2).toInstant()) }.single()

    /** Muda o nome por SQL nativo, sem passar pelo Hibernate. */
    fun renameNatively(email: String, name: String) = dataSource.connection.use { connection ->
        connection.prepareStatement("UPDATE accounts.accounts SET name = ? WHERE email = ?").use {
            it.setString(1, name)
            it.setString(2, email)
            check(it.executeUpdate() == 1) { "nenhuma conta com este e-mail" }
        }
    }

    /** O papel da conta do e-mail, ou nulo. */
    fun roleOf(email: String): String? =
        query("SELECT role FROM accounts.accounts WHERE email = ?", email) { it.getString(1) }.single()

    /** Troca o papel da conta direto na tabela, como outro administrador faria durante a sessão dela. */
    fun changeRole(email: String, role: String?) = dataSource.connection.use { connection ->
        connection.prepareStatement("UPDATE accounts.accounts SET role = ? WHERE email = ?").use {
            it.setString(1, role)
            it.setString(2, email)
            check(it.executeUpdate() == 1) { "nenhuma conta com este e-mail" }
        }
    }

    /** Deixa só estas contas com o papel de Administrador: o banco é o mesmo para todos os testes. */
    fun keepOnlyAdministrators(vararg emails: String) {
        executeAsTheApi("UPDATE accounts.accounts SET role = NULL WHERE role = 'ADMINISTRATOR'")
        emails.forEach { changeRole(it, "ADMINISTRATOR") }
    }

    fun administrators() =
        query("SELECT email FROM accounts.accounts WHERE role = 'ADMINISTRATOR'") { it.getString(1) }.toSet()

    /** Troca o papel em uma transação que só termina depois de [action], como outro pedido ainda em andamento. */
    fun <T> changeRoleWhile(email: String, role: String?, action: () -> T): T = dataSource.connection.use { connection ->
        connection.autoCommit = false
        connection.prepareStatement("UPDATE accounts.accounts SET role = ? WHERE email = ?").use {
            it.setString(1, role)
            it.setString(2, email)
            check(it.executeUpdate() == 1) { "nenhuma conta com este e-mail" }
        }
        try {
            action()
        } finally {
            connection.commit()
            connection.autoCommit = true
        }
    }

    /** Todo o histórico de papéis, como texto. */
    fun roleHistory() = query("SELECT h::text FROM accounts.role_history h") { it.getString(1) }

    /** Cria a conta direto na tabela, para as listas terem muitas sem calcular senhas. Devolve o identificador. */
    fun insertAccount(
        name: String,
        email: String,
        role: String? = null,
        emailConfirmedAt: Instant? = null,
        createdAt: Instant = Instant.now(),
    ): String = dataSource.connection.use { connection ->
        connection.prepareStatement(
            """
            INSERT INTO accounts.accounts (name, email, password_hash, role, email_confirmed_at, created_at)
            VALUES (?, ?, 'x', ?, ?, ?) RETURNING id
            """,
        ).use { statement ->
            listOf(name, email, role).forEachIndexed { index, value -> statement.setString(index + 1, value) }
            statement.setTimestamp(4, emailConfirmedAt?.let(Timestamp::from))
            statement.setTimestamp(5, Timestamp.from(createdAt))
            statement.executeQuery().use { rows -> rows.next(); rows.getString(1) }
        }
    }

    /** O histórico de papéis da conta do e-mail, do mais velho para o mais novo. */
    fun roleHistoryOf(email: String) = query(
        """
        SELECT h.id, h.role_before, h.role_after, h.changed_at, h.changed_by, h.changed_by_system
        FROM accounts.role_history h JOIN accounts.accounts a ON a.id = h.account_id
        WHERE a.email = ? ORDER BY h.id
        """,
        email,
    ) {
        RoleHistoryRow(
            it.getString(1), it.getString(2), it.getString(3), it.getTimestamp(4).toInstant(), it.getString(5),
            it.getString(6),
        )
    }

    /** Quando o aviso de cada mudança de papel da conta saiu, da mais velha para a mais nova. */
    fun roleNoticesOf(email: String) = query(
        """
        SELECT n.sent_at FROM accounts.role_notices n JOIN accounts.role_history h ON h.id = n.role_history_id
        JOIN accounts.accounts a ON a.id = h.account_id WHERE a.email = ? ORDER BY h.id
        """,
        email,
    ) { it.getTimestamp(1).toInstant() }

    /** Quantos pedidos esperam uma trava do banco agora. */
    fun countWaitingForALock() = query("SELECT count(*) FROM pg_locks WHERE NOT granted") { it.getInt(1) }.single()

    /** Roda [sql] com o usuário da API, o mesmo da aplicação. */
    fun executeAsTheApi(sql: String) = dataSource.connection.use { connection ->
        connection.createStatement().use { it.execute(sql) }
    }

    private fun <T> query(sql: String, vararg parameters: String, read: (ResultSet) -> T): List<T> =
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
            }
        }
}

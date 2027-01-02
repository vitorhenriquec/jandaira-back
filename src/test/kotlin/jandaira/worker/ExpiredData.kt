package jandaira.worker

import io.quarkus.runtime.StartupEvent
import io.quarkus.scheduler.SuccessfulExecution
import jakarta.annotation.Priority
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.event.Observes
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

/** As migrações, mais a que grava as linhas vencidas antes de a aplicação ligar. */
const val MIGRATIONS_WITH_EXPIRED_DATA = "db/migration,db/expired"

/** Quantas linhas vencidas aquela migração grava. */
const val EXPIRED_AT_START = 7

/** Linhas que vencem, postas e conferidas direto nas tabelas. */
@ApplicationScoped
class ExpiredData(private val dataSource: DataSource) {
    /** Quantas linhas da migração de teste a limpeza ainda não tocou. */
    fun countFromStart(): Int = query(
        """
        SELECT (SELECT count(*) FROM accounts.failed_sign_ins WHERE network_hmac = 'vencida')
             + (SELECT count(*) FROM accounts.counted_sign_ups WHERE network_hmac = 'vencida')
             + (SELECT count(*) FROM accounts.confirmation_requests WHERE email_hmac = 'vencida')
             + (SELECT count(*) FROM accounts.password_reset_requests WHERE email_hmac = 'vencida')
             + (SELECT count(*) FROM accounts.sessions WHERE token_hash = 'vencida')
             + (SELECT count(*) FROM events.outbox WHERE type = 'test.expired')
        """,
    ).single().toInt()

    fun failedSignIn(at: Instant) = failedSignIns(1, "email".toByteArray(), at).single()

    /** Erros do mesmo e-mail, em ordem sorteada de tempo, todos em [latest] ou antes. */
    fun failedSignIns(count: Int, emailHmac: ByteArray, latest: Instant): List<UUID> = insert(
        """
        INSERT INTO accounts.failed_sign_ins (network_hmac, email_hmac, failed_at)
        SELECT 'rede', ?, ?::timestamptz - CASE WHEN $count = 1 THEN 0 ELSE random() END * interval '1 day'
        FROM generate_series(1, $count) RETURNING id
        """,
        emailHmac, latest,
    )

    fun countedSignUp(at: Instant) = insert(
        "INSERT INTO accounts.counted_sign_ups (network_hmac, outcome, counted_at) VALUES ('rede', 'CREATED', ?) RETURNING id",
        at,
    ).single()

    fun confirmationRequest(at: Instant) = insert(
        "INSERT INTO accounts.confirmation_requests (email_hmac, requested_at) VALUES ('email', ?) RETURNING id", at,
    ).single()

    /** Um pedido de código que não trocou a senha, com ou sem conta. */
    fun resetRequest(at: Instant, account: String? = null, emailHmac: ByteArray = "email".toByteArray()) = insert(
        """
        INSERT INTO accounts.password_reset_requests (email_hmac, network_hmac, account_id, requested_at)
        VALUES (?, 'rede', ?::uuid, ?) RETURNING id
        """,
        emailHmac, account, at,
    ).single()

    /** Muitos pedidos de código do mesmo e-mail. Com códigos sorteados, a ordem dos índices não é a da tabela. */
    fun resetRequests(count: Int, emailHmac: ByteArray, account: String?, at: Instant) = insert(
        """
        INSERT INTO accounts.password_reset_requests (email_hmac, network_hmac, code_hmac, account_id, requested_at)
        SELECT ?, 'rede', uuid_send(gen_random_uuid()), ?::uuid, ? FROM generate_series(1, $count) RETURNING id
        """,
        emailHmac, account, at,
    )

    /** Outras sessões da conta, de outros aparelhos, paradas desde [lastUsedAt]. */
    fun idleSessions(account: String, count: Int, lastUsedAt: Instant) = query(
        """
        INSERT INTO accounts.sessions (token_hash, account_id, last_used_at)
        SELECT uuid_send(gen_random_uuid()), ?::uuid, ? FROM generate_series(1, $count) RETURNING 1
        """,
        account, lastUsedAt,
    )

    /** Um pedido que trocou a senha, e o aviso ainda não saiu. */
    fun resetRequestWithPendingNotice(at: Instant) = insert(
        """
        INSERT INTO accounts.password_reset_requests (email_hmac, network_hmac, code_hmac, requested_at, used_at)
        VALUES ('email', 'rede', 'codigo', ?, ?) RETURNING id
        """,
        at, at,
    ).single()

    /** Um evento que o worker nunca toma: a próxima tentativa fica longe. */
    fun event(createdAt: Instant, handledAt: Instant?) = insert(
        """
        INSERT INTO events.outbox (type, item_id, actor_id, created_at, next_attempt_at, handled_at)
        VALUES ('test.cleanup', uuidv7(), uuidv7(), ?, now() + interval '1 year', ?::timestamptz) RETURNING id
        """,
        createdAt, handledAt,
    ).single()

    /** Quais destas linhas de [table] continuam no banco, na ordem recebida. */
    fun remaining(table: String, ids: List<UUID>): List<UUID> {
        val found = query("SELECT id FROM $table WHERE id = ANY (?)", ids).toSet()
        return ids.filter { it.toString() in found }
    }

    /** Quantos dos três HMACs o pedido de código ainda guarda. */
    fun hmacsOf(resetRequest: UUID): Int = query(
        "SELECT num_nonnulls(email_hmac, network_hmac, code_hmac) FROM accounts.password_reset_requests WHERE id = ANY (?)",
        listOf(resetRequest),
    ).single().toInt()

    /** O último uso anotado da única sessão da conta do e-mail. */
    fun lastUseOf(email: String): Instant = query(
        """
        SELECT to_char(s.last_used_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') FROM accounts.sessions s
        JOIN accounts.accounts a ON a.id = s.account_id WHERE a.email = ?
        """,
        email,
    ).single().let(Instant::parse)

    /** O valor da sequência em que um teste conta as mudanças das sessões. */
    fun sessionChanges(): Int = query("SELECT last_value FROM accounts.session_changes").single().toInt()

    /** Trava a linha em outra conexão, como o pedido de alguém ainda em andamento, enquanto [action] roda. */
    fun locking(table: String, id: UUID, action: () -> Unit) = dataSource.connection.use { connection ->
        connection.autoCommit = false
        try {
            connection.createStatement().use { it.executeQuery("SELECT 1 FROM $table WHERE id = '$id' FOR UPDATE").next() }
            action()
        } finally {
            connection.rollback()
            connection.autoCommit = true
        }
    }

    /** O banco recusa apagar linhas de [table] enquanto [action] roda. */
    fun refusingToDeleteFrom(table: String, action: () -> Unit) {
        execute(
            """
            CREATE FUNCTION accounts.refuse_delete() RETURNS trigger LANGUAGE plpgsql
            AS 'BEGIN RAISE EXCEPTION ''recusado pelo teste''; END';
            CREATE TRIGGER refuse_delete BEFORE DELETE ON $table FOR EACH ROW EXECUTE FUNCTION accounts.refuse_delete()
            """,
        )
        try {
            action()
        } finally {
            execute("DROP FUNCTION accounts.refuse_delete() CASCADE")
        }
    }

    fun execute(sql: String) = dataSource.connection.use { connection -> connection.createStatement().use { it.execute(sql) } }

    private fun insert(sql: String, vararg values: Any?): List<UUID> = query(sql, *values).map(UUID::fromString)

    private fun query(sql: String, vararg values: Any?): List<String> = dataSource.connection.use { connection ->
        connection.prepareStatement(sql).use { statement ->
            values.forEachIndexed { index, value ->
                when (value) {
                    is ByteArray -> statement.setBytes(index + 1, value)
                    is Instant -> statement.setTimestamp(index + 1, Timestamp.from(value))
                    is List<*> -> statement.setArray(index + 1, connection.createArrayOf("uuid", value.toTypedArray()))
                    else -> statement.setString(index + 1, value as String?)
                }
            }
            statement.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.getString(1)) } }
        }
    }
}

/** Diz quando a limpeza que roda ao ligar já terminou: antes disso, ela pode tomar as linhas de um teste. */
@ApplicationScoped
class CleanupAtStart {
    private val finished = CountDownLatch(1)

    fun afterExecution(@Observes event: SuccessfulExecution) {
        if (event.execution.trigger.methodDescription.orEmpty().contains(CleanupWorker::class.java.name)) finished.countDown()
    }

    fun await() = check(finished.await(30, TimeUnit.SECONDS)) { "a limpeza ao ligar não terminou" }
}

/**
 * No lançamento de um comando, segura a aplicação já ligada pelo tempo de uma limpeza rodar, se ela rodasse, e escreve
 * quantas linhas vencidas sobraram. Depois do lançamento, o banco do teste já não existe.
 */
@ApplicationScoped
class ExpiredDataProbe(
    private val expiredData: ExpiredData,
    @ConfigProperty(name = EXPIRED_DATA_PROBE, defaultValue = "false") private val enabled: Boolean,
) {
    fun afterStart(@Observes @Priority(Int.MAX_VALUE) event: StartupEvent) {
        if (!enabled) return
        Thread.sleep(2_500)
        println(remainingExpiredData(expiredData.countFromStart()))
    }
}

const val EXPIRED_DATA_PROBE = "jandaira.teste.conta-vencidas"

fun remainingExpiredData(count: Int) = "Linhas vencidas que ficaram: $count."

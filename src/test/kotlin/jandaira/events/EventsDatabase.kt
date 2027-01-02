package jandaira.events

import jakarta.enterprise.context.ApplicationScoped
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID
import javax.sql.DataSource

/** Uma linha da outbox, como está no banco. */
class OutboxRow(
    val id: String,
    val type: String,
    val itemId: String,
    val actorId: String,
    val attempts: Int,
    val nextAttemptAt: Instant,
    val handledAt: Instant?,
)

/** Alcança direto a outbox, para os testes. */
@ApplicationScoped
class EventsDatabase(private val dataSource: DataSource) {
    fun countEvents() = query("SELECT count(*) FROM events.outbox") { it.getInt(1) }.single()

    /** Toda a outbox, como texto. */
    fun everything() = query("SELECT o::text FROM events.outbox o") { it.getString(1) }

    /** Os eventos da conta do e-mail, do mais velho para o mais novo. */
    fun eventsOf(email: String): List<OutboxRow> = query(
        """
        SELECT o.id, o.type, o.item_id, o.actor_id, o.attempts, o.next_attempt_at, o.handled_at FROM events.outbox o
        JOIN accounts.accounts a ON a.id = o.item_id WHERE a.email = ? ORDER BY o.id
        """,
        email,
        read = ::toRow,
    )

    /** Os eventos de um item, como o pedido de código de troca de senha, do mais velho para o mais novo. */
    fun eventsAbout(item: UUID): List<OutboxRow> = query(
        """
        SELECT id, type, item_id, actor_id, attempts, next_attempt_at, handled_at FROM events.outbox
        WHERE item_id = ?::uuid ORDER BY id
        """,
        item.toString(),
        read = ::toRow,
    )

    fun columnsOfOutbox() = query(
        "SELECT column_name FROM information_schema.columns WHERE table_schema = 'events' AND table_name = 'outbox'",
    ) { it.getString(1) }.toSet()

    /** Faz o evento parecer não tratado e vencido, como se o worker tivesse caído antes de marcá-lo. */
    fun markAsPending(id: String) =
        update("UPDATE events.outbox SET handled_at = NULL, next_attempt_at = now() WHERE id = ?::uuid", id)

    fun row(id: UUID): OutboxRow = query(
        "SELECT id, type, item_id, actor_id, attempts, next_attempt_at, handled_at FROM events.outbox WHERE id = ?::uuid",
        id.toString(),
        read = ::toRow,
    ).single()

    fun deleteEventsOfType(type: String) = update("DELETE FROM events.outbox WHERE type = ?", type)

    /** Trava os eventos dos [items] em outra conexão, como outro worker faria, enquanto [whileLocked] roda. */
    fun lockingEventsOf(items: List<UUID>, whileLocked: (List<UUID>) -> Unit) =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                val locked = connection.prepareStatement(
                    "SELECT id FROM events.outbox WHERE item_id = ANY (?) FOR UPDATE",
                ).use { statement ->
                    statement.setArray(1, connection.createArrayOf("uuid", items.toTypedArray()))
                    statement.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.getObject(1, UUID::class.java)) } }
                }
                check(locked.size == items.size) { "travou ${locked.size} de ${items.size} eventos" }
                whileLocked(locked)
            } finally {
                connection.rollback()
            }
        }

    /** A hora do banco, a dos prazos da outbox. */
    fun now(): Instant = query("SELECT now()") { it.getTimestamp(1).toInstant() }.single()

    private fun toRow(row: ResultSet) = OutboxRow(
        row.getString(1), row.getString(2), row.getString(3), row.getString(4),
        row.getInt(5), row.getTimestamp(6).toInstant(), row.getTimestamp(7)?.toInstant(),
    )

    private fun update(sql: String, vararg parameters: String) =
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeUpdate()
            }
        }

    private fun <T> query(sql: String, vararg parameters: String, read: (ResultSet) -> T): List<T> =
        dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
            }
        }
}

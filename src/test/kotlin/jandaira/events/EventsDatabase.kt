package jandaira.events

import jakarta.enterprise.context.ApplicationScoped
import java.sql.ResultSet
import java.time.Instant
import javax.sql.DataSource

/** Uma linha da outbox, como está no banco. */
class OutboxRow(val id: String, val type: String, val itemId: String, val actorId: String, val publishedAt: Instant?)

/** Alcança direto a outbox, para os testes. */
@ApplicationScoped
class EventsDatabase(private val dataSource: DataSource) {
    fun countEvents() = query("SELECT count(*) FROM events.outbox") { it.getInt(1) }.single()

    /** Os eventos da conta do e-mail, do mais velho para o mais novo. */
    fun eventsOf(email: String): List<OutboxRow> = query(
        """
        SELECT o.id, o.type, o.item_id, o.actor_id, o.published_at FROM events.outbox o
        JOIN accounts.accounts a ON a.id = o.item_id WHERE a.email = ? ORDER BY o.id
        """,
        email,
    ) {
        OutboxRow(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getTimestamp(5)?.toInstant())
    }

    fun columnsOfOutbox() = query(
        "SELECT column_name FROM information_schema.columns WHERE table_schema = 'events' AND table_name = 'outbox'",
    ) { it.getString(1) }.toSet()

    /** Faz o evento parecer não publicado, como se o worker tivesse caído antes de marcá-lo. */
    fun markAsPending(id: String) = update("UPDATE events.outbox SET published_at = NULL WHERE id = ?::uuid", id)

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

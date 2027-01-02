package jandaira.events.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.UuidGenerator
import java.time.Instant
import java.util.UUID

/** Linha de `events.outbox`. */
@Entity
@Table(schema = "events", name = "outbox")
class OutboxEntity(
    @Column(name = "type") var type: String,
    @Column(name = "item_id") var itemId: UUID,
    @Column(name = "actor_id") var actorId: UUID,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null

    @Column(name = "attempts")
    var attempts: Int = 0

    // O banco a preenche com a hora dele: a linha nasce vencida.
    @Column(name = "next_attempt_at", insertable = false)
    var nextAttemptAt: Instant? = null

    @Column(name = "handled_at")
    var handledAt: Instant? = null
}

@ApplicationScoped
class OutboxEntities : PanacheRepositoryBase<OutboxEntity, UUID>

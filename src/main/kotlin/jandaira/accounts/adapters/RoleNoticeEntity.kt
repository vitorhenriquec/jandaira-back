package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

/** Linha de `accounts.role_notices`: o aviso desta mudança de papel já saiu. */
@Entity
@Table(schema = "accounts", name = "role_notices")
class RoleNoticeEntity(
    @Id @Column(name = "role_history_id") var change: UUID,
    @Column(name = "sent_at") var sentAt: Instant,
)

@ApplicationScoped
class RoleNoticeEntities : PanacheRepositoryBase<RoleNoticeEntity, UUID>

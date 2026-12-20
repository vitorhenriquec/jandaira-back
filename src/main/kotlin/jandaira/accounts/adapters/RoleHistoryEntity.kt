package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import org.hibernate.annotations.UuidGenerator
import java.time.Instant
import java.util.UUID

/** Linha de `accounts.role_history`. Imutável: o Hibernate nunca a atualiza, e o banco recusaria (AD-29). */
@Entity
@Immutable
@Table(schema = "accounts", name = "role_history")
class RoleHistoryEntity(
    @Column(name = "account_id") var accountId: UUID,
    @Column(name = "role_before") var roleBefore: String?,
    @Column(name = "role_after") var roleAfter: String?,
    @Column(name = "changed_at") var changedAt: Instant,
    /** A conta que trocou o papel pela tela. Nula quando foi um comando. */
    @Column(name = "changed_by") var changedBy: UUID?,
    /** O nome do comando que trocou o papel. Nulo quando foi uma conta. */
    @Column(name = "changed_by_system") var changedBySystem: String?,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null
}

@ApplicationScoped
class RoleHistoryEntities : PanacheRepositoryBase<RoleHistoryEntity, UUID>

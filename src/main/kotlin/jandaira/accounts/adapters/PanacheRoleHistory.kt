package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.RoleHistory
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.RecordedRoleChange
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import java.util.UUID

// O UUIDv7 segue a ordem do tempo. A hora, não: duas mudanças podem ter a mesma.
private val NEWEST_FIRST = Sort.descending("id")

@ApplicationScoped
class PanacheRoleHistory(private val entities: RoleHistoryEntities) : RoleHistory {
    override fun add(change: RoleChange): UUID {
        val (person, system) = when (val author = change.author) {
            is RoleChangeAuthor.Person -> author.account.value to null
            is RoleChangeAuthor.System -> null to author.command
        }
        val entity = RoleHistoryEntity(
            change.account.value, change.before?.name, change.after?.name, change.changedAt, person, system,
        )
        entities.persist(entity)
        return checkNotNull(entity.id)
    }

    override fun find(change: UUID): RecordedRoleChange? = entities.findById(change)?.let(::toRecorded)

    override fun latestOf(account: AccountId, count: Int): List<RecordedRoleChange> =
        entities.find("accountId = ?1", NEWEST_FIRST, account.value).page(0, count).list().map(::toRecorded)

    private fun toRecorded(entity: RoleHistoryEntity) = RecordedRoleChange(
        checkNotNull(entity.id),
        RoleChange(
            AccountId(entity.accountId), entity.roleBefore?.let(Role::valueOf), entity.roleAfter?.let(Role::valueOf),
            entity.changedAt, authorOf(entity),
        ),
    )

    /** O banco garante que sempre há um só dos dois. */
    private fun authorOf(entity: RoleHistoryEntity): RoleChangeAuthor =
        entity.changedBy?.let { RoleChangeAuthor.Person(AccountId(it)) }
            ?: RoleChangeAuthor.System(checkNotNull(entity.changedBySystem))
}

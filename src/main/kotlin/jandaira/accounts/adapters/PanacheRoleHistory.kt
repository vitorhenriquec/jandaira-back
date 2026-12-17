package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.RoleHistory
import jandaira.accounts.domain.RoleChange

@ApplicationScoped
class PanacheRoleHistory(private val entities: RoleHistoryEntities) : RoleHistory {
    override fun add(change: RoleChange) {
        entities.persist(
            RoleHistoryEntity(
                change.account.value, change.before?.name, change.after.name, change.changedAt, change.systemAuthor,
            ),
        )
    }
}

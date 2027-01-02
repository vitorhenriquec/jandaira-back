package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.RoleNotices
import java.time.Instant
import java.util.UUID

// Dois workers podem enviar o mesmo aviso: o segundo não falha ao marcar, o que o faria enviar de novo.
private const val INSERT_NOTICE = """
    insert into RoleNoticeEntity (change, sentAt) values (:change, :sentAt) on conflict (change) do nothing
"""

@ApplicationScoped
class PanacheRoleNotices(private val entities: RoleNoticeEntities) : RoleNotices {
    override fun wasSent(change: UUID): Boolean = entities.findById(change) != null

    @Transactional
    override fun markSent(change: UUID, sentAt: Instant) {
        entities.getSession().createMutationQuery(INSERT_NOTICE)
            .setParameter("change", change)
            .setParameter("sentAt", sentAt)
            .execute()
    }
}

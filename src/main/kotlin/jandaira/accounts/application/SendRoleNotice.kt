package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.context.control.ActivateRequestContext
import java.time.Clock
import java.util.UUID

@ApplicationScoped
class SendRoleNotice(
    private val roleHistory: RoleHistory,
    private val notices: RoleNotices,
    private val accounts: Accounts,
    private val mailer: RoleNoticeMailer,
    private val clock: Clock,
) {
    /**
     * Avisa a pessoa do papel que ela ganhou na mudança [change]. Se o papel mudou de novo, descarta: só a última
     * mudança da conta vale. A mesma mudança entregue de novo não envia outra. Sem transação em volta: o envio demora
     * e não pode prender o banco. Se o envio falha, o erro sobe e nada fica marcado; quem chamou tenta de novo.
     */
    @ActivateRequestContext
    fun execute(change: UUID) {
        val granted = roleHistory.find(change)?.change ?: return
        // Quem só perde o papel não recebe aviso.
        val role = granted.after ?: return
        if (notices.wasSent(change)) return
        if (roleHistory.latestOf(granted.account, 1).first().id != change) return
        // A conta pode ter sido apagada depois da mudança: não há a quem escrever.
        val recipient = accounts.find(granted.account) ?: return
        mailer.sendRoleGranted(recipient, role)
        notices.markSent(change, clock.instant())
    }
}

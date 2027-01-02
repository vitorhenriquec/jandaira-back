package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.context.control.ActivateRequestContext
import java.time.Clock
import java.util.UUID

@ApplicationScoped
class SendPasswordChangeNotice(
    private val requests: PasswordResetRequests,
    private val accounts: Accounts,
    private val mailer: PasswordChangeMailer,
    private val clock: Clock,
) {
    /**
     * Avisa a dona da conta da troca feita com o pedido [request], com a hora da troca, por mais que o aviso atrase. O
     * mesmo pedido entregue de novo não envia outra. Sem transação em volta: o envio demora e não pode prender o
     * banco. Se o envio falha, o erro sobe e nada fica marcado; quem chamou tenta de novo.
     */
    @ActivateRequestContext
    fun execute(request: UUID) {
        // Conta apagada leva os pedidos junto: não há a quem escrever.
        val reset = requests.find(request) ?: return
        val changedAt = reset.usedAt ?: return
        if (reset.changeNoticeSentAt != null) return
        val recipient = reset.accountId?.let(accounts::find) ?: return
        mailer.sendPasswordChanged(recipient, changedAt)
        requests.markChangeNoticeSent(request, clock.instant())
    }
}

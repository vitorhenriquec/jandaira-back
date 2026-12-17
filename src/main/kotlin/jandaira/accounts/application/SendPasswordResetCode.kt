package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.context.control.ActivateRequestContext
import java.time.Clock
import java.util.UUID

@ApplicationScoped
class SendPasswordResetCode(
    private val requests: PasswordResetRequests,
    private val accounts: Accounts,
    private val codes: ResetCodes,
    private val mailer: PasswordResetMailer,
    private val clock: Clock,
) {
    /**
     * Sorteia o código e envia a mensagem do pedido [request]. O mesmo pedido entregue de novo não envia outra. Sem
     * conta, ou 15 minutos depois do pedido, descarta sem enviar (AD-31). Sem transação em volta: o envio demora e não
     * pode prender o banco. Se o envio falha, o erro sobe e nada fica marcado como enviado; quem chamou tenta de novo,
     * com outro código.
     */
    @ActivateRequestContext
    fun execute(request: UUID) {
        val reset = requests.find(request) ?: return
        if (reset.isSettled) return
        val now = clock.instant()
        // A conta pode não existir, ou ter sido apagada depois do pedido: não há a quem escrever.
        val recipient = reset.accountId?.let(accounts::find)
        if (recipient == null || reset.isTooLateToSend(now)) return requests.markDiscarded(request, now)
        val code = codes.generate()
        val codeHash = codes.hash(recipient.email, code)
        requests.prepare(request, codeHash)
        mailer.send(recipient, code)
        requests.markSent(request, codeHash, clock.instant())
    }
}

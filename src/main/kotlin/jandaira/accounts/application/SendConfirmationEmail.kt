package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.context.control.ActivateRequestContext
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.CONFIRMATION_LINK_VALIDITY
import java.time.Clock
import java.util.UUID

@ApplicationScoped
class SendConfirmationEmail(
    private val accounts: Accounts,
    private val confirmations: EmailConfirmations,
    private val tokens: ConfirmationTokens,
    private val mailer: ConfirmationMailer,
    private val clock: Clock,
) {
    /**
     * Envia a mensagem de confirmação pedida por [request]. O mesmo pedido entregue de novo, ou um mais velho que o
     * último enviado, não envia outra. Sem transação em volta: o envio demora e não pode prender o banco.
     * Se o envio falha, o erro sobe e nada fica marcado como enviado; quem chamou tenta de novo.
     */
    @ActivateRequestContext
    fun execute(request: UUID, account: AccountId) {
        if (confirmations.alreadySent(account, request)) return
        // A conta pode ter sido apagada depois do pedido: não há a quem escrever.
        val recipient = accounts.find(account) ?: return
        val token = tokens.generate()
        val tokenHash = tokens.hash(token)
        confirmations.prepare(account, request, tokenHash)
        mailer.send(recipient, token)
        val sentAt = clock.instant()
        confirmations.markSent(account, tokenHash, sentAt, sentAt + CONFIRMATION_LINK_VALIDITY)
    }
}

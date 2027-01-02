package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.RequestLimit
import jandaira.accounts.domain.Session
import java.time.Clock
import java.time.Duration

// AD-31: para o mesmo e-mail, 1 por minuto, 5 por hora e 10 por dia, contando a mensagem do cadastro.
// A janela corre: quem chega ao limite espera só o que falta para completar a hora ou o dia.
private val LIMITS = listOf(
    RequestLimit(maximum = 1, window = Duration.ofMinutes(1)),
    RequestLimit(maximum = 5, window = Duration.ofHours(1)),
    RequestLimit(maximum = 10, window = Duration.ofDays(1)),
)
private val MOST_COUNTED = LIMITS.maxOf { it.maximum }

@ApplicationScoped
class RequestConfirmationEmail(
    private val requests: ConfirmationRequests,
    private val accountEvents: AccountEvents,
    private val clock: Clock,
) {
    /**
     * Pede outra mensagem de confirmação para a conta aberta. A contagem e o evento são gravados juntos, sob trava:
     * dois pedidos ao mesmo tempo não passam do limite. Só o pedido aceito conta.
     */
    @Transactional
    fun execute(session: Session): ConfirmationRequestResult {
        if (session.isEmailConfirmed) return ConfirmationRequestResult.AlreadyConfirmed
        val email = session.accountEmail
        requests.lockUntilCommit(email)
        remainingWait(email)?.let { return ConfirmationRequestResult.MustWait(it) }
        requests.add(email, clock.instant())
        accountEvents.confirmationRequested(session.accountId)
        return ConfirmationRequestResult.Accepted
    }

    /** Devolve nulo se a pessoa pode pedir. Se mais de um limite barra, vale a espera maior. */
    private fun remainingWait(email: String): Duration? {
        val now = clock.instant()
        val latest = requests.latestOf(email, MOST_COUNTED)
        return LIMITS.mapNotNull { it.remainingWait(latest, now) }.maxOrNull()
    }
}

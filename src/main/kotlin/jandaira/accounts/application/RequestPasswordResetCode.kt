package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.RequestLimit
import jandaira.accounts.domain.ResetCodeLimit
import jandaira.accounts.domain.Violation
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Como terminou um pedido de código de troca de senha. */
sealed interface ResetCodeRequestResult {
    /** O pedido entrou, com ou sem conta para o e-mail. */
    data object Accepted : ResetCodeRequestResult

    /** O e-mail está fora da regra. */
    class Refused(val violations: List<Violation>) : ResetCodeRequestResult

    /** Houve pedidos demais: falta [remaining], por causa de [limit]. A recusa não conta como pedido. */
    class MustWait(val remaining: Duration, val limit: ResetCodeLimit) : ResetCodeRequestResult
}

// AD-31: as janelas correm. Quem chega ao limite espera só o que falta para completar o minuto, a hora ou o dia.
private val EMAIL_LIMITS = listOf(
    RequestLimit(maximum = 1, window = Duration.ofMinutes(1)) to ResetCodeLimit.MINUTE,
    RequestLimit(maximum = 5, window = Duration.ofHours(1)) to ResetCodeLimit.EMAIL,
    RequestLimit(maximum = 10, window = Duration.ofDays(1)) to ResetCodeLimit.EMAIL,
)
private val MOST_COUNTED = EMAIL_LIMITS.maxOf { (limit) -> limit.maximum }
private val NETWORK_LIMIT = RequestLimit(maximum = 60, window = Duration.ofHours(1))

@ApplicationScoped
class RequestPasswordResetCode(
    private val accounts: Accounts,
    private val requests: PasswordResetRequests,
    private val accountEvents: AccountEvents,
    private val clock: Clock,
) {
    /**
     * Grava o pedido e o evento, com ou sem conta para o e-mail: o mesmo trabalho, os mesmos limites e a mesma resposta
     * nos dois casos (AD-31). Não espera o envio, que é do worker. A contagem é feita sob trava: pedidos ao mesmo tempo
     * não passam do limite. O pedido recusado não grava nada.
     */
    @Transactional
    fun execute(emailText: String, network: ClientNetwork): ResetCodeRequestResult {
        val email = Email.check(emailText)
        if (email !is Accepted) return ResetCodeRequestResult.Refused(email.violations)
        val address = email.value.value
        requests.lockUntilCommit(address, network)
        val now = clock.instant()
        findWait(address, network, now)?.let { return it }
        val account = accounts.findByEmail(email.value)
        accountEvents.passwordResetRequested(requests.add(address, network, account?.id, now))
        return ResetCodeRequestResult.Accepted
    }

    /** Devolve nulo se a pessoa pode pedir. Se mais de um limite barra, vale a espera maior. */
    private fun findWait(email: String, network: ClientNetwork, now: Instant): ResetCodeRequestResult.MustWait? {
        val latestOfEmail = requests.latestOf(email, MOST_COUNTED)
        val latestOfNetwork = requests.latestOf(network, NETWORK_LIMIT.maximum)
        val waits = EMAIL_LIMITS.map { (limit, reason) -> limit.remainingWait(latestOfEmail, now) to reason } +
            (NETWORK_LIMIT.remainingWait(latestOfNetwork, now) to ResetCodeLimit.NETWORK)
        return waits.mapNotNull { (wait, reason) -> wait?.let { ResetCodeRequestResult.MustWait(it, reason) } }
            .maxByOrNull { it.remaining }
    }
}

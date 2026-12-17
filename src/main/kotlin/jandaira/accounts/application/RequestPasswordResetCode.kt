package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Violation
import java.time.Clock

@ApplicationScoped
class RequestPasswordResetCode(
    private val accounts: Accounts,
    private val requests: PasswordResetRequests,
    private val accountEvents: AccountEvents,
    private val clock: Clock,
) {
    /**
     * Grava o pedido e o evento, com ou sem conta para o e-mail: o mesmo trabalho e a mesma resposta nos dois casos
     * (AD-31). Não espera o envio, que é do worker. Devolve o que está errado no e-mail, ou nada se o pedido entrou.
     */
    @Transactional
    fun execute(emailText: String): List<Violation> {
        val email = Email.check(emailText)
        if (email !is Accepted) return email.violations
        val account = accounts.findByEmail(email.value)
        val request = requests.add(email.value.value, account?.id, clock.instant())
        accountEvents.passwordResetRequested(request)
        return emptyList()
    }
}

package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.AttemptLimit
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import jandaira.accounts.domain.RequestLimit
import jandaira.accounts.domain.SignUpLimit
import java.time.Clock
import java.time.Duration

// A janela corre: uma formação com a escola toda no mesmo Wi-Fi cabe em uma hora.
private val ACCOUNTS_LIMIT = RequestLimit(maximum = 60, window = Duration.ofHours(1))

// A espera é inteira, a partir da última resposta: quem lista e-mails não volta a tentar conforme as antigas saem.
private val USED_EMAILS_LIMIT = AttemptLimit(maximum = 20, window = Duration.ofMinutes(15))

@ApplicationScoped
class ReadSignUpWait(private val countedSignUps: CountedSignUps, private val clock: Clock) {
    /** Devolve nulo se a rede pode criar contas. Se os dois limites barram, vale a espera maior. */
    fun execute(network: ClientNetwork): AccountCreation.MustWait? {
        val now = clock.instant()
        val accounts = countedSignUps.latestOf(network, CountedSignUp.CREATED, ACCOUNTS_LIMIT.maximum)
        val usedEmails = countedSignUps.latestOf(network, CountedSignUp.EMAIL_ALREADY_USED, USED_EMAILS_LIMIT.maximum)
        return listOfNotNull(
            ACCOUNTS_LIMIT.remainingWait(accounts, now)?.let { AccountCreation.MustWait(it, SignUpLimit.ACCOUNTS) },
            USED_EMAILS_LIMIT.remainingWait(usedEmails, now)?.let { AccountCreation.MustWait(it, SignUpLimit.USED_EMAILS) },
        ).maxByOrNull { it.remaining }
    }
}

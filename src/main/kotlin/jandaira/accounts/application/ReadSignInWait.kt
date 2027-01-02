package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.AttemptLimit
import jandaira.accounts.domain.ClientNetwork
import java.time.Clock
import java.time.Duration

private val WINDOW = Duration.ofMinutes(15)
private val EMAIL_LIMIT = AttemptLimit(maximum = 5, window = WINDOW)

// Bem maior: uma escola inteira pode estar atrás do mesmo endereço.
private val NETWORK_LIMIT = AttemptLimit(maximum = 100, window = WINDOW)

@ApplicationScoped
class ReadSignInWait(private val failedSignIns: FailedSignIns, private val clock: Clock) {
    /** Devolve nulo se a pessoa pode tentar. Se os dois limites barram, vale a espera maior. */
    fun execute(email: String, network: ClientNetwork): Duration? {
        val now = clock.instant()
        return listOfNotNull(
            EMAIL_LIMIT.remainingWait(failedSignIns.latestOf(email, network, EMAIL_LIMIT.maximum), now),
            NETWORK_LIMIT.remainingWait(failedSignIns.latestOf(network, NETWORK_LIMIT.maximum), now),
        ).maxOrNull()
    }
}

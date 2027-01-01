package jandaira.accounts.application

import jandaira.accounts.domain.SignUpLimit
import jandaira.accounts.domain.Violation
import java.time.Duration

/** Como terminou um pedido de cadastro. */
sealed interface AccountCreation {
    class Created(val openedSession: OpenedSession) : AccountCreation

    class Refused(val violations: List<Violation>) : AccountCreation

    data object EmailAlreadyUsed : AccountCreation

    /** A rede passou de um limite: falta [remaining], por causa de [limit]. Não diz se o e-mail tem conta. */
    class MustWait(val remaining: Duration, val limit: SignUpLimit) : AccountCreation
}

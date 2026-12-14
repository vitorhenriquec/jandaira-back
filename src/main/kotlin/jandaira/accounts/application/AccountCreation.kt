package jandaira.accounts.application

import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.Violation

/** Como terminou um pedido de cadastro. */
sealed interface AccountCreation {
    class Created(val accountName: String, val sessionToken: SessionToken) : AccountCreation

    class Refused(val violations: List<Violation>) : AccountCreation

    data object EmailAlreadyUsed : AccountCreation
}

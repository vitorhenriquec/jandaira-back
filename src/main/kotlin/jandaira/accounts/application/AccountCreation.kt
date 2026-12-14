package jandaira.accounts.application

import jandaira.accounts.domain.Violation

/** Como terminou um pedido de cadastro. */
sealed interface AccountCreation {
    class Created(val openedSession: OpenedSession) : AccountCreation

    class Refused(val violations: List<Violation>) : AccountCreation

    data object EmailAlreadyUsed : AccountCreation
}

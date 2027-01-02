package jandaira.accounts.application

/** Como terminou o comando que dá o papel de Administrador. */
sealed interface GrantAdministratorResult {
    data object Granted : GrantAdministratorResult

    /** Nada mudou, nem o histórico. */
    data object AlreadyAdministrator : GrantAdministratorResult

    data object EmailNotConfirmed : GrantAdministratorResult

    /** Também quando o texto nem é um e-mail. */
    data object AccountNotFound : GrantAdministratorResult
}

package jandaira.accounts.application

import jandaira.accounts.domain.AccountPage

/** Como terminou um pedido da lista de usuários. */
sealed interface ListAccountsResult {
    class Listed(val page: AccountPage) : ListAccountsResult

    data object NoSession : ListAccountsResult

    /** A conta não tem o papel de Administrador: para ela, a lista não existe (AD-16). */
    data object NotAdministrator : ListAccountsResult

    /** Algum valor do pedido não é um dos previstos. Não diz qual, para não repetir o que foi buscado. */
    data object UnknownValue : ListAccountsResult
}

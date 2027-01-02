package jandaira.accounts.domain

/** Ordem da lista de usuários. O identificador desempata. */
enum class AccountOrder {
    NAME_ASC,
    NAME_DESC,
    NEWEST,
    OLDEST,
}

package jandaira.accounts.domain

/** Conta que já existe. O nome e o resumo da senha foram conferidos no cadastro. */
class Account(val id: AccountId, val name: String, val passwordHash: PasswordHash) {
    override fun toString() = "Account(***)"
}

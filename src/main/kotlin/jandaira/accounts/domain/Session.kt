package jandaira.accounts.domain

/** De quem é a conta aberta em um navegador. */
class Session(val accountId: AccountId, val accountName: String) {
    override fun toString() = "Session(***)"
}

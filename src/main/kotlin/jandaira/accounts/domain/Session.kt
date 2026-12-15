package jandaira.accounts.domain

/** De quem é a conta aberta em um navegador, e se o e-mail dela já foi confirmado. */
class Session(
    val accountId: AccountId,
    val accountName: String,
    val accountEmail: String,
    val isEmailConfirmed: Boolean,
) {
    override fun toString() = "Session(***)"
}

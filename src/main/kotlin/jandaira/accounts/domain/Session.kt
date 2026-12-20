package jandaira.accounts.domain

/** De quem é a conta aberta em um navegador, se o e-mail dela já foi confirmado e o papel que ela tem. */
class Session(
    val accountId: AccountId,
    val accountName: String,
    val accountEmail: String,
    val isEmailConfirmed: Boolean,
    val role: Role? = null,
) {
    val isAdministrator get() = role == Role.ADMINISTRATOR

    val isReviewer get() = role == Role.REVIEWER

    override fun toString() = "Session(***)"
}

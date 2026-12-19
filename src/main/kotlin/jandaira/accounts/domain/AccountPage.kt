package jandaira.accounts.domain

/** Uma conta na lista de usuários: só o que a tela do administrador mostra. */
class ListedAccount(
    val id: AccountId,
    val name: String,
    val email: String,
    val role: Role?,
    val isEmailConfirmed: Boolean,
) {
    override fun toString() = "ListedAccount(***)"
}

/** As contas de uma página e quantas a lista tem ao todo. Além da última página, não há contas, só o total. */
class AccountPage(val items: List<ListedAccount>, val total: Long)

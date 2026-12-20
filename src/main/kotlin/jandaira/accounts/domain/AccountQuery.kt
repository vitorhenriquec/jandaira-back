package jandaira.accounts.domain

/** O pedido da lista de usuários, como chegou. O que não veio, ou veio vazio, vale o padrão. */
class AccountQueryText(
    val search: String? = null,
    val role: String? = null,
    val order: String? = null,
    val page: String? = null,
    val size: String? = null,
) {
    // A busca pode ser o nome ou o e-mail de alguém.
    override fun toString() = "AccountQueryText(***)"
}

/** Quais contas a lista mostra, em que ordem e em que página. Sem papel, mostra todas. */
class AccountQuery private constructor(
    val search: AccountSearch,
    val role: Role?,
    val order: AccountOrder,
    val page: RequestedPage,
) {
    companion object {
        /** Devolve nulo se algum valor não é um dos previstos. */
        fun check(text: AccountQueryText): AccountQuery? {
            val search = AccountSearch.check(text.search.orEmpty()) ?: return null
            val role = text.role.ifGiven { name -> Role.entries.find { it.name == name } ?: return null }
            val order = text.order.ifGiven { name -> AccountOrder.entries.find { it.name == name } ?: return null }
            val index = text.page.ifGiven { it.toIntOrNull() ?: return null }
            val size = text.size.ifGiven { it.toIntOrNull() ?: return null }
            val page = RequestedPage.check(index ?: 0, size ?: RequestedPage.DEFAULT_SIZE) ?: return null
            return AccountQuery(search, role, order ?: AccountOrder.NAME_ASC, page)
        }

        private inline fun <T> String?.ifGiven(read: (String) -> T): T? = if (isNullOrEmpty()) null else read(this)
    }
}

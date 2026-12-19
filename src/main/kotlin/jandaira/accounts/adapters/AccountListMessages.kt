package jandaira.accounts.adapters

import jandaira.accounts.domain.AccountPage
import jandaira.accounts.domain.ListedAccount
import jandaira.accounts.domain.Role
import org.eclipse.microprofile.openapi.annotations.media.Schema
import java.util.UUID

/** Só estes cinco dados saem da API: a lista não precisa de mais nada da pessoa. */
@Schema(name = "ListedAccount")
class ListedAccountResponse(account: ListedAccount) {
    @get:Schema(required = true)
    val id: UUID = account.id.value

    @get:Schema(required = true)
    val name: String = account.name

    @get:Schema(required = true)
    val email: String = account.email

    @get:Schema(required = true, nullable = true, description = "Nulo se a conta não tem papel.")
    val role: Role? = account.role

    @get:Schema(required = true, description = "Falso até a pessoa confirmar o e-mail pelo link da mensagem.")
    val emailConfirmed: Boolean = account.isEmailConfirmed
}

@Schema(name = "AccountPage")
class AccountPageResponse(page: AccountPage) {
    @get:Schema(required = true, description = "As contas da página pedida. Vazio se ela passa da última.")
    val items: List<ListedAccountResponse> = page.items.map(::ListedAccountResponse)

    @get:Schema(required = true, description = "Quantas contas correspondem à busca e ao papel, em todas as páginas.")
    val total: Long = page.total
}

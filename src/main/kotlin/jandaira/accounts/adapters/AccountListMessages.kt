package jandaira.accounts.adapters

import jandaira.accounts.domain.AccountPage
import jandaira.accounts.domain.ListedAccount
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

    // Como texto: com o próprio Role, que aceita nulo, o contrato diria que vale qualquer palavra.
    @get:Schema(
        required = true, enumeration = ["REVIEWER", "ADMINISTRATOR"], description = "Nulo se a conta não tem papel.",
    )
    val role: String? = account.role?.name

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

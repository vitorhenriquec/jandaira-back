package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ListAccountsResult.Listed
import jandaira.accounts.application.ListAccountsResult.NoSession
import jandaira.accounts.application.ListAccountsResult.NotAdministrator
import jandaira.accounts.application.ListAccountsResult.UnknownValue
import jandaira.accounts.domain.AccountQuery
import jandaira.accounts.domain.AccountQueryText
import jandaira.accounts.domain.SessionToken

/** Só o administrador vê a lista de usuários (AD-16). */
@ApplicationScoped
class ListAccounts(private val readSession: ReadSession, private val accounts: AccountListing) {
    /** A recusa vem antes de olhar o pedido: quem não pode ver a lista não descobre nada sobre ela. */
    fun execute(token: SessionToken?, text: AccountQueryText): ListAccountsResult {
        val session = token?.let(readSession::execute) ?: return NoSession
        if (!session.isAdministrator) return NotAdministrator
        val query = AccountQuery.check(text) ?: return UnknownValue
        return Listed(accounts.find(query))
    }
}

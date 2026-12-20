package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.AccountRole
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.SessionToken

/** Lê uma conta para a tela "Mudar papel", só para o administrador (AD-16). */
@ApplicationScoped
class ReadAccountRole(
    private val readSession: ReadSession,
    private val accounts: Accounts,
    private val roleHistory: RoleHistory,
) {
    fun execute(token: SessionToken?, accountText: String): AccountRoleResult {
        val session = token?.let(readSession::execute) ?: return NoSession
        if (!session.isAdministrator) return NotAdministrator
        val id = AccountId.check(accountText) ?: return AccountNotFound
        // Antes da conta: se o papel muda entre as duas leituras, a mudança vista fica velha, e a troca é recusada.
        // Ao contrário, a tela mostraria o papel velho com a mudança nova, e a troca passaria.
        val lastChange = roleHistory.latestOf(id, 1).firstOrNull()?.id
        val account = accounts.read(id) ?: return AccountNotFound
        val isOnly = account.role == Role.ADMINISTRATOR && accounts.countAdministrators() == 1L
        return Found(AccountRole(account, account.role, lastChange, isOnly))
    }
}

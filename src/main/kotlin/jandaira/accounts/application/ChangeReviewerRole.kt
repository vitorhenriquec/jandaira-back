package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.AlreadyChanged
import jandaira.accounts.application.AccountRoleResult.EmailNotConfirmed
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.application.AccountRoleResult.UnknownValue
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.AccountRole
import jandaira.accounts.domain.RequestedRole
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import jandaira.accounts.domain.SessionToken
import java.time.Clock
import java.util.UUID

/** O administrador dá ou tira o papel de Revisor. "Desfazer" é o mesmo pedido, com o papel de antes. */
@ApplicationScoped
class ChangeReviewerRole(
    private val readSession: ReadSession,
    private val accounts: Accounts,
    private val roleHistory: RoleHistory,
    private val events: AccountEvents,
    private val clock: Clock,
) {
    /**
     * O papel, a linha do histórico e o evento do e-mail valem juntos, ou nenhum. A recusa por falta de permissão vem
     * antes de olhar o pedido: quem não é administrador não descobre nada sobre a conta.
     */
    @Transactional
    fun execute(token: SessionToken?, text: RequestedRoleText): AccountRoleResult {
        val session = token?.let(readSession::execute) ?: return NoSession
        if (!session.isAdministrator) return NotAdministrator
        val requested = RequestedRole.check(text) ?: return UnknownValue
        val account = AccountId.check(text.account)?.let(accounts::lock) ?: return AccountNotFound
        return changeLocked(account, requested, session.accountId)
    }

    private fun changeLocked(account: Account, requested: RequestedRole, author: AccountId): AccountRoleResult {
        val changes = roleHistory.latestOf(account.id, 2)
        val latest = changes.getOrNull(0)
        val unchanged = Found(AccountRole(account, account.role, latest?.id))
        // Um toque repetido, ou a resposta que se perdeu: vem antes do 409, que diria que foi outra pessoa.
        if (requested.isAnsweredBy(latest, changes.getOrNull(1), author)) return unchanged
        if (latest?.id != requested.lastChange) return AlreadyChanged
        if (account.role == Role.ADMINISTRATOR) return AccountNotFound
        if (account.role == requested.role) return unchanged
        if (requested.role != null && !account.isEmailConfirmed) return EmailNotConfirmed
        return Found(AccountRole(account, requested.role, record(account, requested.role, author)))
    }

    private fun record(account: Account, role: Role?, author: AccountId): UUID {
        accounts.changeRole(account.id, role)
        val change = RoleChange(account.id, account.role, role, clock.instant(), RoleChangeAuthor.Person(author))
        val id = roleHistory.add(change)
        // Quem só perde o papel não recebe e-mail.
        if (role != null) events.roleGranted(id, author)
        return id
    }
}

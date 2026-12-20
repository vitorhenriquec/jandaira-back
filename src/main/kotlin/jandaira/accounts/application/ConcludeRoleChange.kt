package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.AlreadyChanged
import jandaira.accounts.application.AccountRoleResult.EmailNotConfirmed
import jandaira.accounts.application.AccountRoleResult.Found
import jandaira.accounts.application.AccountRoleResult.LastAdministrator
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.AccountRole
import jandaira.accounts.domain.RequestedRole
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Role.ADMINISTRATOR
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.RoleChangeAuthor
import java.time.Clock
import java.util.UUID

/**
 * Troca o papel sob trava. O papel, a linha do histórico e o evento do e-mail valem juntos, ou nenhum. A trava é sempre
 * a primeira leitura da transação: de uma conta já lida, o Hibernate devolveria o papel de antes da espera.
 */
@ApplicationScoped
class ConcludeRoleChange(
    private val accounts: Accounts,
    private val roleHistory: RoleHistory,
    private val events: AccountEvents,
    private val clock: Clock,
) {
    /** Só para a mudança entre "Sem papel" e Revisor. */
    @Transactional
    fun withoutPassword(id: AccountId, requested: RequestedRole, author: AccountId): AccountRoleResult {
        val account = accounts.lock(id) ?: return AccountNotFound
        // Virou administradora enquanto este pedido esperava a trava, e ninguém conferiu a senha.
        if (account.role == ADMINISTRATOR) return AlreadyChanged
        return changeLocked(account, requested, author, isLastAdministrator = false)
    }

    /** Só depois de conferir a senha de [author]. Quem perdeu o papel durante a espera não muda mais nada. */
    @Transactional
    fun withPassword(id: AccountId, requested: RequestedRole, author: AccountId): AccountRoleResult {
        val locked = accounts.lockWithAdministrators(id)
        val administrators = locked.filter { it.role == ADMINISTRATOR }.map { it.id }
        if (author !in administrators) return NotAdministrator
        val account = locked.firstOrNull { it.id == id } ?: return AccountNotFound
        return changeLocked(account, requested, author, isLastAdministrator = administrators == listOf(id))
    }

    private fun changeLocked(
        account: Account,
        requested: RequestedRole,
        author: AccountId,
        isLastAdministrator: Boolean,
    ): AccountRoleResult {
        val changes = roleHistory.latestOf(account.id, 2)
        val latest = changes.getOrNull(0)
        // Um toque repetido, ou a resposta que se perdeu: vem antes do 409, que diria que foi outra pessoa.
        if (requested.isAnsweredBy(latest, changes.getOrNull(1), author)) return found(account, account.role, latest?.id)
        if (latest?.id != requested.lastChange) return AlreadyChanged
        if (account.role == requested.role) return found(account, account.role, latest?.id)
        if (requested.role != null && !account.isEmailConfirmed) return EmailNotConfirmed
        if (isLastAdministrator) return LastAdministrator
        return found(account, requested.role, record(account, requested.role, author))
    }

    private fun found(account: Account, role: Role?, lastChange: UUID?): AccountRoleResult {
        val isOnly = role == ADMINISTRATOR && accounts.countAdministrators() == 1L
        return Found(AccountRole(account, role, lastChange, isOnly))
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

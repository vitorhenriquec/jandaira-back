package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.AccountRoleResult.AccountNotFound
import jandaira.accounts.application.AccountRoleResult.AlreadyChanged
import jandaira.accounts.application.AccountRoleResult.MustWait
import jandaira.accounts.application.AccountRoleResult.NoSession
import jandaira.accounts.application.AccountRoleResult.NotAdministrator
import jandaira.accounts.application.AccountRoleResult.PasswordMissing
import jandaira.accounts.application.AccountRoleResult.PasswordWrong
import jandaira.accounts.application.AccountRoleResult.UnknownValue
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.RequestedRole
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken

/**
 * O administrador dá ou tira um papel. Se a mudança envolve o de Administrador, confirma antes a própria senha.
 * "Desfazer" é o mesmo pedido, com o papel de antes.
 */
@ApplicationScoped
class ChangeAccountRole(
    private val readSession: ReadSession,
    private val accounts: Accounts,
    private val roleHistory: RoleHistory,
    private val confirmPassword: ConfirmPassword,
    private val concludeRoleChange: ConcludeRoleChange,
) {
    /**
     * A recusa por falta de permissão vem antes de olhar o pedido: quem não é administrador não descobre nada sobre a
     * conta, nem conta erro de senha. Não abre transação: o cálculo da senha demora e prenderia uma conexão do banco.
     */
    fun execute(token: SessionToken?, text: RequestedRoleText, network: ClientNetwork): AccountRoleResult {
        val session = token?.let(readSession::execute) ?: return NoSession
        if (!session.isAdministrator) return NotAdministrator
        val requested = RequestedRole.check(text) ?: return UnknownValue
        // A conta antes do histórico: se ela acabou de virar administradora, a mudança nova também é vista, e a
        // resposta é 409. Ao contrário, a API pediria uma senha que a tela de quem pede não mostrou.
        val account = AccountId.check(text.account)?.let(accounts::read) ?: return AccountNotFound
        if (!requested.needsPassword(account.role)) {
            return concludeRoleChange.withoutPassword(account.id, requested, session.accountId)
        }
        if (isOutdated(account.id, requested, session.accountId)) return AlreadyChanged
        return refusePassword(session, requested, network)
            ?: concludeRoleChange.withPassword(account.id, requested, session.accountId)
    }

    private fun isOutdated(account: AccountId, requested: RequestedRole, author: AccountId): Boolean {
        val changes = roleHistory.latestOf(account, 2)
        val latest = changes.getOrNull(0)
        return latest?.id != requested.lastChange && !requested.isAnsweredBy(latest, changes.getOrNull(1), author)
    }

    /** Devolve nulo se a senha confere. */
    private fun refusePassword(session: Session, requested: RequestedRole, network: ClientNetwork): AccountRoleResult? {
        val password = requested.password ?: return PasswordMissing
        return when (val check = confirmPassword.execute(session, password, network)) {
            PasswordCheck.Right -> null
            PasswordCheck.Wrong -> PasswordWrong
            is PasswordCheck.MustWait -> MustWait(check.remaining)
        }
    }
}

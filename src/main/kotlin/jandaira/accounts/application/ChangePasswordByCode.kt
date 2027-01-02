package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.ResetPermissionHash
import jandaira.accounts.domain.Violation
import java.time.Clock

/** Como terminou a troca de senha pelo código. */
sealed interface PasswordChange {
    /** Senha trocada, a conta fechada em todos os aparelhos. Nenhuma sessão abre. */
    data object Changed : PasswordChange

    /** A senha nova está fora da regra. A permissão continua valendo. */
    class Refused(val violations: List<Violation>) : PasswordChange

    /** Sem permissão, ou ela venceu, já foi usada ou foi trocada. A senha não muda. */
    data object Expired : PasswordChange
}

@ApplicationScoped
class ChangePasswordByCode(
    private val requests: PasswordResetRequests,
    private val permissions: ResetPermissions,
    private val passwordHasher: PasswordHasher,
    private val concludePasswordChange: ConcludePasswordChange,
    private val clock: Clock,
) {
    /**
     * Não abre transação: o cálculo da senha demora e prenderia uma conexão do banco. Por isso a permissão é
     * conferida duas vezes: antes, para não calcular à toa, e na conclusão, que a gasta.
     */
    fun execute(permission: ResetPermission?, passwordText: String): PasswordChange {
        val permissionHash = permission?.let(permissions::hash) ?: return PasswordChange.Expired
        val account = findPermittedAccount(permissionHash) ?: return PasswordChange.Expired
        val password = Password.check(passwordText)
        if (password !is Accepted) return PasswordChange.Refused(password.violations)
        return concludePasswordChange.execute(permissionHash, account, passwordHasher.hash(password.value))
    }

    private fun findPermittedAccount(permissionHash: ResetPermissionHash): AccountId? {
        val reset = requests.findByPermission(permissionHash) ?: return null
        return reset.accountId.takeIf { reset.permitsChange(clock.instant()) }
    }
}

@ApplicationScoped
class ConcludePasswordChange(
    private val requests: PasswordResetRequests,
    private val accounts: Accounts,
    private val sessions: Sessions,
    private val failedSignIns: FailedSignIns,
    private val accountEvents: AccountEvents,
    private val clock: Clock,
) {
    /**
     * Tudo junto, ou nada (AD-31): gasta a permissão e troca os outros pedidos do e-mail, troca a senha, fecha todas
     * as sessões, zera as entradas erradas do e-mail, confirma o e-mail, que o código provou ser da pessoa, e pede o
     * aviso da troca.
     */
    @Transactional
    fun execute(permissionHash: ResetPermissionHash, account: AccountId, passwordHash: PasswordHash): PasswordChange {
        val now = clock.instant()
        // Dois envios ao mesmo tempo: só um gasta a permissão.
        val request = requests.markUsed(permissionHash, now) ?: return PasswordChange.Expired
        accounts.changePassword(account, passwordHash)
        sessions.closeAllOf(account)
        accounts.find(account)?.let { failedSignIns.forget(it.email) }
        accounts.confirmEmail(account, now)
        accountEvents.passwordChanged(request, account)
        return PasswordChange.Changed
    }
}

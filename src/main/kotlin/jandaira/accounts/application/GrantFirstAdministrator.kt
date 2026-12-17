package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.GrantAdministratorResult.AccountNotFound
import jandaira.accounts.application.GrantAdministratorResult.AlreadyAdministrator
import jandaira.accounts.application.GrantAdministratorResult.EmailNotConfirmed
import jandaira.accounts.application.GrantAdministratorResult.Granted
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChange
import java.time.Clock

/** Nome do comando no servidor. No histórico, é o autor da troca, como "Sistema" (AD-29). */
const val GRANT_ADMINISTRATOR_COMMAND = "grant-administrator"

/** O primeiro administrador nasce de um comando no servidor, sobre uma conta com e-mail confirmado (AD-16). */
@ApplicationScoped
class GrantFirstAdministrator(
    private val accounts: Accounts,
    private val roleHistory: RoleHistory,
    private val clock: Clock,
) {
    /** O papel e a linha do histórico valem juntos, ou nenhum dos dois. */
    @Transactional
    fun execute(emailText: String): GrantAdministratorResult {
        val account = findAccount(emailText) ?: return AccountNotFound
        if (!account.isEmailConfirmed) return EmailNotConfirmed
        if (account.role == Role.ADMINISTRATOR) return AlreadyAdministrator
        // Outro comando, ao mesmo tempo, já deu o papel: uma só linha no histórico.
        if (!accounts.changeRole(account.id, account.role, Role.ADMINISTRATOR)) return AlreadyAdministrator
        roleHistory.add(
            RoleChange(account.id, account.role, Role.ADMINISTRATOR, clock.instant(), GRANT_ADMINISTRATOR_COMMAND),
        )
        return Granted
    }

    private fun findAccount(emailText: String): Account? =
        when (val email = Email.check(emailText)) {
            is Accepted -> accounts.findByEmail(email.value)
            else -> null
        }
}

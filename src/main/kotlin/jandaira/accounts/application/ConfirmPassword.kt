package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.Session

/** A pessoa com a conta aberta confirma a própria senha. A sessão continua aberta, com qualquer resposta. */
@ApplicationScoped
class ConfirmPassword(
    private val accounts: Accounts,
    private val passwordHasher: PasswordHasher,
    private val readSignInWait: ReadSignInWait,
    private val countPasswordCheck: CountPasswordCheck,
) {
    /** Não abre transação, e confere a espera duas vezes, pelo mesmo motivo de [SignIn.execute]. */
    fun execute(session: Session, password: String, network: ClientNetwork): PasswordCheck {
        val email = session.accountEmail
        readSignInWait.execute(email, network)?.let { return PasswordCheck.MustWait(it) }
        val matches = accounts.read(session.accountId)
            ?.let { passwordHasher.matches(PasswordAttempt(password), it.passwordHash) } ?: false
        return countPasswordCheck.execute(email, network, matches)
    }
}

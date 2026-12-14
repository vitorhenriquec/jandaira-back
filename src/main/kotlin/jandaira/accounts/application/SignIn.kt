package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.normalizeEmail

@ApplicationScoped
class SignIn(
    private val accounts: Accounts,
    private val passwordHasher: PasswordHasher,
    private val readSignInWait: ReadSignInWait,
    private val concludeSignIn: ConcludeSignIn,
) {
    /**
     * Não abre transação: o cálculo da senha demora e prenderia uma conexão do banco. Por isso a espera é
     * conferida duas vezes: antes, para não calcular à toa, e na conclusão, sob trava.
     */
    fun execute(
        emailText: String,
        passwordText: String,
        network: ClientNetwork,
        previousToken: SessionToken?,
    ): SignInResult {
        val email = normalizeEmail(emailText)
        readSignInWait.execute(email, network)?.let { return SignInResult.MustWait(it) }
        return concludeSignIn.execute(email, network, checkPassword(emailText, passwordText), previousToken)
    }

    /** Devolve nulo se o e-mail ou a senha não confere, sem dizer qual dos dois. */
    private fun checkPassword(emailText: String, passwordText: String): Session? {
        val account = findAccount(emailText)
        // Sem conta, o cálculo acontece do mesmo jeito: o tempo da resposta não pode dizer se ela existe.
        val passwordHash = account?.passwordHash ?: passwordHasher.decoyHash
        val matches = passwordHasher.matches(PasswordAttempt(passwordText), passwordHash)
        return if (account != null && matches) Session(account.id, account.name) else null
    }

    private fun findAccount(emailText: String): Account? =
        when (val email = Email.check(emailText)) {
            is Accepted -> accounts.findByEmail(email.value)
            else -> null
        }
}

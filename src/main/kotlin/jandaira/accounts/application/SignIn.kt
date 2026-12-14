package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class SignIn(
    private val accounts: Accounts,
    private val passwordHasher: PasswordHasher,
    private val openSession: OpenSession,
) {
    /**
     * Devolve nulo se o e-mail ou a senha não confere, sem dizer qual dos dois.
     * Não abre transação: o cálculo da senha demora e prenderia uma conexão do banco.
     */
    fun execute(emailText: String, passwordText: String, previousToken: SessionToken?): OpenedSession? {
        val account = findAccount(emailText)
        // Sem conta, o cálculo acontece do mesmo jeito: o tempo da resposta não pode dizer se ela existe.
        val passwordHash = account?.passwordHash ?: passwordHasher.decoyHash
        val matches = passwordHasher.matches(PasswordAttempt(passwordText), passwordHash)
        if (account == null || !matches) return null
        return openSession.execute(Session(account.id, account.name), previousToken)
    }

    private fun findAccount(emailText: String): Account? =
        when (val email = Email.check(emailText)) {
            is Accepted -> accounts.findByEmail(email.value)
            else -> null
        }
}

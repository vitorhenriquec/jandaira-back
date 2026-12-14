package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PersonName

@ApplicationScoped
class CreateAccount(
    private val accounts: Accounts,
    private val sessions: Sessions,
    private val passwordHasher: PasswordHasher,
    private val sessionTokens: SessionTokens,
) {
    /** Conta e sessão são gravadas juntas: se uma falha, a outra não vale. */
    @Transactional
    fun execute(nameText: String, emailText: String, passwordText: String): AccountCreation {
        val name = PersonName.check(nameText)
        val email = Email.check(emailText)
        val password = Password.check(passwordText)
        if (name !is Accepted || email !is Accepted || password !is Accepted) {
            return AccountCreation.Refused(name.violations + email.violations + password.violations)
        }
        // O resumo demora; calculado antes, não prende uma conexão do banco enquanto isso.
        val passwordHash = passwordHasher.hash(password.value)
        val account = accounts.add(name.value, email.value, passwordHash) ?: return AccountCreation.EmailAlreadyUsed
        return openSession(account, name.value)
    }

    private fun openSession(account: AccountId, name: PersonName): AccountCreation {
        val token = sessionTokens.generate()
        sessions.open(account, sessionTokens.hash(token))
        return AccountCreation.Created(name.value, token)
    }
}

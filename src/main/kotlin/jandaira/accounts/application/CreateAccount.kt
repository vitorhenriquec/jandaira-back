package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class CreateAccount(
    private val passwordHasher: PasswordHasher,
    private val readSignUpWait: ReadSignUpWait,
    private val concludeSignUp: ConcludeSignUp,
) {
    /**
     * Não abre transação: o resumo da senha demora e prenderia uma conexão do banco. Por isso a espera é conferida
     * duas vezes: antes, para não calcular à toa, e na conclusão, sob trava.
     */
    fun execute(
        nameText: String,
        emailText: String,
        passwordText: String,
        network: ClientNetwork,
        previousToken: SessionToken?,
    ): AccountCreation {
        val name = PersonName.check(nameText)
        val email = Email.check(emailText)
        val password = Password.check(passwordText)
        if (name !is Accepted || email !is Accepted || password !is Accepted) {
            return AccountCreation.Refused(name.violations + email.violations + password.violations)
        }
        readSignUpWait.execute(network)?.let { return it }
        val passwordHash = passwordHasher.hash(password.value)
        return concludeSignUp.execute(name.value, email.value, passwordHash, network, previousToken)
    }
}

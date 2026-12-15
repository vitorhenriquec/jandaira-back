package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import java.time.Clock

@ApplicationScoped
class CreateAccount(
    private val accounts: Accounts,
    private val passwordHasher: PasswordHasher,
    private val openSession: OpenSession,
    private val accountEvents: AccountEvents,
    private val confirmationRequests: ConfirmationRequests,
    private val clock: Clock,
) {
    /**
     * Conta, pedido da mensagem de confirmação, contagem desse pedido e sessão são gravados juntos: se um falha,
     * nenhum vale. A mensagem do cadastro conta no limite de "Enviar a mensagem de novo" (AD-31).
     */
    @Transactional
    fun execute(
        nameText: String,
        emailText: String,
        passwordText: String,
        previousToken: SessionToken?,
    ): AccountCreation {
        val name = PersonName.check(nameText)
        val email = Email.check(emailText)
        val password = Password.check(passwordText)
        if (name !is Accepted || email !is Accepted || password !is Accepted) {
            return AccountCreation.Refused(name.violations + email.violations + password.violations)
        }
        // O resumo demora; calculado antes, não prende uma conexão do banco enquanto isso.
        val passwordHash = passwordHasher.hash(password.value)
        val account = accounts.add(name.value, email.value, passwordHash) ?: return AccountCreation.EmailAlreadyUsed
        accountEvents.confirmationRequested(account)
        confirmationRequests.add(email.value.value, clock.instant())
        // A conta nasce sem o e-mail confirmado: só o link da mensagem o confirma.
        val session = Session(account, name.value.value, email.value.value, isEmailConfirmed = false)
        return AccountCreation.Created(openSession.execute(session, previousToken))
    }
}

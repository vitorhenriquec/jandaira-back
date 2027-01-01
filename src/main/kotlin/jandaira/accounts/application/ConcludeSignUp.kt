package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import java.time.Clock

@ApplicationScoped
class ConcludeSignUp(
    private val countedSignUps: CountedSignUps,
    private val readSignUpWait: ReadSignUpWait,
    private val accounts: Accounts,
    private val openSession: OpenSession,
    private val accountEvents: AccountEvents,
    private val confirmationRequests: ConfirmationRequests,
    private val clock: Clock,
) {
    /**
     * A trava da rede vem antes de tudo: pedidos juntos não passam de nenhum limite. Conta, contagem, pedido da
     * mensagem de confirmação e sessão são gravados juntos: se um falha, nenhum vale. "Já existe uma conta" também
     * grava a contagem, então não pode virar exceção, que a desfaria.
     */
    @Transactional
    fun execute(
        name: PersonName,
        email: Email,
        passwordHash: PasswordHash,
        network: ClientNetwork,
        previousToken: SessionToken?,
    ): AccountCreation {
        countedSignUps.lockUntilCommit(network)
        readSignUpWait.execute(network)?.let { return it }
        val account = accounts.add(name, email, passwordHash)
        if (account == null) {
            countedSignUps.add(network, CountedSignUp.EMAIL_ALREADY_USED, clock.instant())
            return AccountCreation.EmailAlreadyUsed
        }
        countedSignUps.add(network, CountedSignUp.CREATED, clock.instant())
        requestConfirmation(account, email)
        // A conta nasce sem o e-mail confirmado: só o link da mensagem o confirma.
        val session = Session(account, name.value, email.value, isEmailConfirmed = false)
        return AccountCreation.Created(openSession.execute(session, previousToken))
    }

    /** A mensagem do cadastro conta no limite de "Enviar a mensagem de novo" (AD-31). */
    private fun requestConfirmation(account: AccountId, email: Email) {
        accountEvents.confirmationRequested(account)
        confirmationRequests.add(email.value, clock.instant())
    }
}

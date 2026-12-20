package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class ConcludeSignIn(
    private val countPasswordCheck: CountPasswordCheck,
    private val openSession: OpenSession,
) {
    /** Recebe a sessão a abrir, ou nulo se o e-mail ou a senha não confere. */
    @Transactional
    fun execute(email: String, network: ClientNetwork, session: Session?, previousToken: SessionToken?): SignInResult {
        val check = countPasswordCheck.execute(email, network, matches = session != null)
        if (check is PasswordCheck.MustWait) return SignInResult.MustWait(check.remaining)
        if (session == null) return SignInResult.Refused
        return SignInResult.Opened(openSession.execute(session, previousToken))
    }
}

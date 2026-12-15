package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import java.time.Clock

@ApplicationScoped
class ConcludeSignIn(
    private val readSignInWait: ReadSignInWait,
    private val failedSignIns: FailedSignIns,
    private val openSession: OpenSession,
    private val clock: Clock,
) {
    /**
     * Recebe a sessão a abrir, ou nulo se o e-mail ou a senha não confere. Confere a espera de novo, sob trava,
     * porque o limite pode ter chegado durante o cálculo da senha: nesse caso, a resposta não diz se ela estava certa.
     */
    @Transactional
    fun execute(email: String, network: ClientNetwork, session: Session?, previousToken: SessionToken?): SignInResult {
        failedSignIns.lockUntilCommit(email, network)
        readSignInWait.execute(email, network)?.let { return SignInResult.MustWait(it) }
        if (session == null) {
            failedSignIns.add(email, network, clock.instant())
            return SignInResult.Refused
        }
        failedSignIns.forget(email)
        return SignInResult.Opened(openSession.execute(session, previousToken))
    }
}

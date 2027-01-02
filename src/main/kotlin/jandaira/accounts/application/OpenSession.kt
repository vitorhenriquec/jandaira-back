package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import java.time.Clock

/** Sessão que acabou de abrir, com o código que só o navegador da pessoa vai guardar. */
class OpenedSession(val session: Session, val token: SessionToken)

@ApplicationScoped
class OpenSession(
    private val sessions: Sessions,
    private val sessionTokens: SessionTokens,
    private val clock: Clock,
) {
    /**
     * Fecha a conta que estava aberta neste navegador, mesmo que seja a mesma, e abre a nova: as duas
     * mudanças valem juntas. As sessões de outros aparelhos continuam.
     */
    @Transactional
    fun execute(session: Session, previousToken: SessionToken?): OpenedSession {
        previousToken?.let { sessions.close(sessionTokens.hash(it)) }
        val token = sessionTokens.generate()
        sessions.open(session.accountId, sessionTokens.hash(token), clock.instant())
        return OpenedSession(session, token)
    }
}

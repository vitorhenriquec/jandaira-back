package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import java.time.Clock

@ApplicationScoped
class ReadSession(
    private val sessions: Sessions,
    private val sessionTokens: SessionTokens,
    private val clock: Clock,
) {
    /**
     * Devolve nulo se não há conta aberta. Todo pedido que depende da conta aberta passa por aqui, então é aqui que o
     * uso da sessão é anotado, no máximo uma vez por hora (AD-26).
     */
    fun execute(token: SessionToken): Session? {
        val tokenHash = sessionTokens.hash(token)
        val session = sessions.find(tokenHash) ?: return null
        val now = clock.instant()
        if (session.isUseNoteDue(now)) sessions.noteUse(tokenHash, now)
        return session
    }
}

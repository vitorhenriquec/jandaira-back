package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class ReadSession(private val sessions: Sessions, private val sessionTokens: SessionTokens) {
    /** Devolve nulo se não há conta aberta. */
    fun execute(token: SessionToken): Session? = sessions.find(sessionTokens.hash(token))
}

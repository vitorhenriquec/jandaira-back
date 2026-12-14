package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class ReadSession(private val sessions: Sessions, private val sessionTokens: SessionTokens) {
    /** Nome da pessoa que está com a conta aberta, ou nulo se não há conta aberta. */
    fun accountName(token: SessionToken): String? = sessions.accountNameOf(sessionTokens.hash(token))
}

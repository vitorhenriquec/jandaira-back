package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class CloseSession(private val sessions: Sessions, private val sessionTokens: SessionTokens) {
    /** Fecha só esta sessão; as de outros aparelhos continuam. Fechar a que já acabou não é erro. */
    @Transactional
    fun execute(token: SessionToken) = sessions.close(sessionTokens.hash(token))
}

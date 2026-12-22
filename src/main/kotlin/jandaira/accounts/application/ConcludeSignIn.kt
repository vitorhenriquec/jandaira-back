package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.SessionToken

@ApplicationScoped
class ConcludeSignIn(
    private val countPasswordCheck: CountPasswordCheck,
    private val openSession: OpenSession,
) {
    /**
     * Recebe a conta cuja senha conferiu, ou nulo se o e-mail ou a senha não confere. A sessão só abre se a senha ainda
     * vale no fim da contagem.
     */
    @Transactional
    fun execute(email: String, network: ClientNetwork, account: Account?, previousToken: SessionToken?): SignInResult {
        val check = countPasswordCheck.execute(email, network, account?.passwordHash)
        if (check is PasswordCheck.MustWait) return SignInResult.MustWait(check.remaining)
        if (check != PasswordCheck.Right || account == null) return SignInResult.Refused
        return SignInResult.Opened(openSession.execute(account.toSession(), previousToken))
    }
}

package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.ConfirmationToken
import java.time.Clock

@ApplicationScoped
class ConfirmEmail(
    private val confirmations: EmailConfirmations,
    private val accounts: Accounts,
    private val tokens: ConfirmationTokens,
    private val clock: Clock,
) {
    /**
     * Confirma o e-mail da conta do link e gasta o link, juntos. Não abre sessão: a página pode estar no aparelho de
     * outra pessoa (AD-31). Devolve falso quando o link não vale mais, sem dizer por quê.
     */
    @Transactional
    fun execute(token: ConfirmationToken): Boolean {
        val tokenHash = tokens.hash(token)
        val now = clock.instant()
        val account = confirmations.findValid(tokenHash, now) ?: return false
        // Dois toques ao mesmo tempo: só um gasta o link.
        if (!confirmations.markUsed(tokenHash, now)) return false
        accounts.confirmEmail(account, now)
        return true
    }
}

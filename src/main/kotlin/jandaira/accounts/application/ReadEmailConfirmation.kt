package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.ConfirmationToken
import java.time.Clock

@ApplicationScoped
class ReadEmailConfirmation(
    private val confirmations: EmailConfirmations,
    private val accounts: Accounts,
    private val tokens: ConfirmationTokens,
    private val clock: Clock,
) {
    /**
     * Nome e e-mail da conta do link, para a pessoa conferir se são dela. Só lê: alguns sistemas de e-mail abrem
     * os links sozinhos, e abrir não pode confirmar (AD-31). Nulo quando o link não vale mais, sem dizer por quê.
     */
    fun execute(token: ConfirmationToken): AccountContact? {
        val account = confirmations.findValid(tokens.hash(token), clock.instant()) ?: return null
        return accounts.find(account)
    }
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ConfirmationTokens
import jandaira.accounts.domain.ConfirmationToken
import jandaira.accounts.domain.ConfirmationTokenHash

@ApplicationScoped
class RandomConfirmationTokens : ConfirmationTokens {
    override fun generate() = ConfirmationToken(RandomCodes.generate())

    override fun hash(token: ConfirmationToken) = ConfirmationTokenHash(RandomCodes.hash(token.value))
}

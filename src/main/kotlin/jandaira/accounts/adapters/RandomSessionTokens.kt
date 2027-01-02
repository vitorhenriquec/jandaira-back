package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SessionTokens
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash

@ApplicationScoped
class RandomSessionTokens : SessionTokens {
    override fun generate() = SessionToken(RandomCodes.generate())

    override fun hash(token: SessionToken) = SessionTokenHash(RandomCodes.hash(token.value))
}

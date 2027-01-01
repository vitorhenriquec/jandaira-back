package jandaira.accounts.application

import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash

interface SessionTokens {
    fun generate(): SessionToken

    fun hash(token: SessionToken): SessionTokenHash
}

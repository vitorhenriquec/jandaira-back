package jandaira.accounts.application

import jandaira.accounts.domain.ConfirmationToken
import jandaira.accounts.domain.ConfirmationTokenHash

interface ConfirmationTokens {
    fun generate(): ConfirmationToken

    fun hash(token: ConfirmationToken): ConfirmationTokenHash
}

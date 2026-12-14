package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.SessionTokenHash

interface Sessions {
    fun open(account: AccountId, tokenHash: SessionTokenHash)

    /** Nome da pessoa dona da sessão, ou nulo se a sessão não existe. */
    fun accountNameOf(tokenHash: SessionTokenHash): String?

    /** Apaga a sessão. Se ela não existe, não faz nada. */
    fun close(tokenHash: SessionTokenHash)
}

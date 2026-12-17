package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionTokenHash

interface Sessions {
    fun open(account: AccountId, tokenHash: SessionTokenHash)

    /** Devolve nulo se a sessão não existe. */
    fun find(tokenHash: SessionTokenHash): Session?

    /** Apaga a sessão. Se ela não existe, não faz nada. */
    fun close(tokenHash: SessionTokenHash)

    /** Apaga todas as sessões da conta, em todos os aparelhos. */
    fun closeAllOf(account: AccountId)
}

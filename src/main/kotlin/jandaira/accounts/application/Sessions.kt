package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionTokenHash
import java.time.Instant

interface Sessions {
    fun open(account: AccountId, tokenHash: SessionTokenHash, at: Instant)

    /** Devolve nulo se a sessão não existe. */
    fun find(tokenHash: SessionTokenHash): Session?

    /**
     * Anota que a sessão foi usada em [at], na hora, em transação própria. De dois pedidos ao mesmo tempo, só o primeiro
     * anota. Se a sessão não existe mais, não faz nada.
     */
    fun noteUse(tokenHash: SessionTokenHash, at: Instant)

    /** Apaga a sessão. Se ela não existe, não faz nada. */
    fun close(tokenHash: SessionTokenHash)

    /** Apaga todas as sessões da conta, em todos os aparelhos. */
    fun closeAllOf(account: AccountId)
}

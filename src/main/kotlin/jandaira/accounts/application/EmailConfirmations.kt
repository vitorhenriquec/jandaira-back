package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationTokenHash
import java.time.Instant
import java.util.UUID

/** O link de confirmação de cada conta. Só o último gravado existe. */
interface EmailConfirmations {
    /** Se já saiu a mensagem deste pedido, ou de um mais novo. Os ids dos pedidos seguem a ordem do tempo. */
    fun alreadySent(account: AccountId, request: UUID): Boolean

    /** Grava o link novo, ainda sem envio, no lugar do anterior, que deixa de valer. */
    fun prepare(account: AccountId, request: UUID, tokenHash: ConfirmationTokenHash)

    /** O servidor de e-mail aceitou a mensagem com este link. */
    fun markSent(account: AccountId, tokenHash: ConfirmationTokenHash, sentAt: Instant, expiresAt: Instant)
}

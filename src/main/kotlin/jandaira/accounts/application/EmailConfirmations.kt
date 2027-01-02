package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationTokenHash
import java.time.Instant
import java.util.UUID

/** O link de confirmação de cada conta. Só o último gravado existe. */
interface EmailConfirmations {
    /**
     * Se este pedido já não precisa de mensagem: a dele já saiu, ou um pedido mais novo já foi gravado, enviado ou
     * não. Os ids dos pedidos seguem a ordem do tempo.
     */
    fun alreadySent(account: AccountId, request: UUID): Boolean

    /** Grava o link novo, ainda sem envio, no lugar do anterior, que deixa de valer. */
    fun prepare(account: AccountId, request: UUID, tokenHash: ConfirmationTokenHash)

    /** O servidor de e-mail aceitou a mensagem com este link. */
    fun markSent(account: AccountId, tokenHash: ConfirmationTokenHash, sentAt: Instant, expiresAt: Instant)

    /**
     * A conta do link que ainda vale em [now]: enviado, sem uso e antes do prazo. Nulo para link usado, vencido,
     * trocado por um mais novo, nunca enviado ou que não existe, sem dizer qual.
     */
    fun findValid(tokenHash: ConfirmationTokenHash, now: Instant): AccountId?

    /** Gasta o link, se ele ainda vale em [usedAt]. Devolve falso se outro pedido o gastou antes. */
    fun markUsed(tokenHash: ConfirmationTokenHash, usedAt: Instant): Boolean
}

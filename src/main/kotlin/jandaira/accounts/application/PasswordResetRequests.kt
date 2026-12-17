package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

/** Pedidos de código de troca de senha. O e-mail chega já normalizado e só é guardado como HMAC. */
interface PasswordResetRequests {
    /** Grava o pedido, com ou sem conta, e devolve o id dele. */
    fun add(email: String, account: AccountId?, requestedAt: Instant): UUID

    fun find(request: UUID): PasswordReset?

    /** O worker não envia este pedido: não há conta, ou passou do prazo. */
    fun markDiscarded(request: UUID, at: Instant)

    /** Grava o HMAC do código sorteado, ainda sem envio. O de uma tentativa anterior, que não saiu, deixa de valer. */
    fun prepare(request: UUID, codeHash: ResetCodeHash)

    /**
     * O servidor de e-mail aceitou a mensagem com este código: marca o envio e troca os pedidos mais velhos do mesmo
     * e-mail, que deixam de valer. Só o último enviado vale.
     */
    fun markSent(request: UUID, codeHash: ResetCodeHash, sentAt: Instant)

    /** O pedido do e-mail com este código, o mais recente se houver mais de um, ou nulo. */
    fun findByCode(email: String, codeHash: ResetCodeHash): PasswordReset?

    /** Guarda a permissão de troca no pedido. Uma permissão anterior do mesmo pedido deixa de valer. */
    fun grantPermission(request: UUID, permissionHash: ResetPermissionHash, expiresAt: Instant)

    fun findByPermission(permissionHash: ResetPermissionHash): PasswordReset?

    /**
     * Gasta a permissão, se ela ainda vale em [usedAt], e troca os outros pedidos do mesmo e-mail que ainda não foram
     * usados, enviados ou não. Devolve falso se outro pedido a gastou antes.
     */
    fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): Boolean
}

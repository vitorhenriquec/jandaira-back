package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

/**
 * Pedidos de código de troca de senha. O e-mail chega já normalizado, e ele e a rede só são guardados como HMAC. Cada
 * linha é um pedido aceito: elas mesmas são a contagem dos limites de pedidos.
 */
interface PasswordResetRequests {
    /** Faz esperar quem pede, confere ou gasta um código do mesmo e-mail até o fim da transação. */
    fun lockUntilCommit(email: String)

    /** O mesmo, e também quem pede um código da mesma rede. */
    fun lockUntilCommit(email: String, network: ClientNetwork)

    /** Momentos dos últimos pedidos do e-mail, do mais novo para o mais antigo. */
    fun latestOf(email: String, count: Int): List<Instant>

    /** Momentos dos últimos pedidos da rede, com qualquer e-mail, do mais novo para o mais antigo. */
    fun latestOf(network: ClientNetwork, count: Int): List<Instant>

    /** Grava o pedido, com ou sem conta, e devolve o id dele. */
    fun add(email: String, network: ClientNetwork, account: AccountId?, requestedAt: Instant): UUID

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

    /** O pedido mais novo do e-mail, enviado ou não, ou nulo. */
    fun findLatest(email: String): PasswordReset?

    /**
     * Soma um código errado ao pedido [latest] e a todos os do e-mail ainda não usados nem trocados, até 5 em cada um:
     * enquanto a mensagem nova não sai, o código anterior ainda vale e também gasta as tentativas dele.
     */
    fun countFailure(email: String, latest: UUID)

    /** O pedido do e-mail com este código, o mais recente se houver mais de um, ou nulo. */
    fun findByCode(email: String, codeHash: ResetCodeHash): PasswordReset?

    /** Guarda a permissão de troca no pedido. Uma permissão anterior do mesmo pedido deixa de valer. */
    fun grantPermission(request: UUID, permissionHash: ResetPermissionHash, expiresAt: Instant)

    fun findByPermission(permissionHash: ResetPermissionHash): PasswordReset?

    /**
     * Gasta a permissão, se ela ainda vale em [usedAt], e troca os outros pedidos do mesmo e-mail que ainda não foram
     * usados, enviados ou não. Devolve o id do pedido gasto, ou nulo se ela não vale mais ou outro envio a gastou antes.
     */
    fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): UUID?

    /** O aviso da troca feita com este pedido saiu. Se já estava marcado, por outro worker, fica a primeira hora. */
    fun markChangeNoticeSent(request: UUID, at: Instant)
}

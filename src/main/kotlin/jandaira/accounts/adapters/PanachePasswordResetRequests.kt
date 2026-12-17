package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

// Sem envio, o prazo do código não começou: um pedido enviado vem antes. Entre dois enviados, o mais novo.
private const val BY_CODE =
    "from PasswordResetRequestEntity where emailHmac = ?1 and codeHmac = ?2 order by sentAt desc nulls last, id desc"

private const val NOT_USED_NOR_REPLACED = "usedAt is null and replacedAt is null"

// A mesma regra de PasswordReset.permitsChange, dentro do update: de dois envios ao mesmo tempo, só um muda a linha.
private const val VALID_PERMISSION =
    "permissionHash = ?1 and $NOT_USED_NOR_REPLACED and discardedAt is null and permissionExpiresAt > ?2"

/** Cada passo do worker grava na hora, na própria transação: entre eles vem o envio, que pode demorar. */
@ApplicationScoped
class PanachePasswordResetRequests(
    private val entities: PasswordResetRequestEntities,
    private val hmac: AccountHmac,
) : PasswordResetRequests {
    @Transactional
    override fun add(email: String, account: AccountId?, requestedAt: Instant): UUID {
        val entity = PasswordResetRequestEntity(hmac.of(email), account?.value, requestedAt)
        entities.persist(entity)
        return checkNotNull(entity.id)
    }

    override fun find(request: UUID): PasswordReset? = entities.findById(request)?.let(::toPasswordReset)

    @Transactional
    override fun markDiscarded(request: UUID, at: Instant) {
        entities.update("discardedAt = ?1 where id = ?2 and discardedAt is null", at, request)
    }

    @Transactional
    override fun prepare(request: UUID, codeHash: ResetCodeHash) {
        entities.update("codeHmac = ?1 where id = ?2 and sentAt is null", codeHash.bytes, request)
    }

    // Só o código que acabou de sair, e só se nenhum mais novo o trocou durante o envio.
    @Transactional
    override fun markSent(request: UUID, codeHash: ResetCodeHash, sentAt: Instant) {
        val sent = entities.update(
            "sentAt = ?1 where id = ?2 and codeHmac = ?3 and sentAt is null and replacedAt is null",
            sentAt, request, codeHash.bytes,
        )
        if (sent == 0) return
        val emailHmac = checkNotNull(entities.findById(request)).emailHmac
        // O PostgreSQL compara UUIDs byte a byte; no UUIDv7, isso é a ordem do tempo.
        entities.update(
            "replacedAt = ?1 where emailHmac = ?2 and id < ?3 and $NOT_USED_NOR_REPLACED",
            sentAt, emailHmac, request,
        )
    }

    override fun findByCode(email: String, codeHash: ResetCodeHash): PasswordReset? =
        entities.find(BY_CODE, hmac.of(email), codeHash.bytes).firstResult()?.let(::toPasswordReset)

    @Transactional
    override fun grantPermission(request: UUID, permissionHash: ResetPermissionHash, expiresAt: Instant) {
        entities.update(
            "permissionHash = ?1, permissionExpiresAt = ?2 where id = ?3",
            permissionHash.bytes, expiresAt, request,
        )
    }

    override fun findByPermission(permissionHash: ResetPermissionHash): PasswordReset? =
        entities.find("permissionHash = ?1", permissionHash.bytes).firstResult()?.let(::toPasswordReset)

    @Transactional
    override fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): Boolean {
        if (entities.update("usedAt = ?2 where $VALID_PERMISSION", permissionHash.bytes, usedAt) == 0) return false
        val used = checkNotNull(entities.find("permissionHash = ?1", permissionHash.bytes).firstResult())
        entities.update(
            "replacedAt = ?1 where emailHmac = ?2 and id <> ?3 and $NOT_USED_NOR_REPLACED",
            usedAt, used.emailHmac, checkNotNull(used.id),
        )
        return true
    }

    private fun toPasswordReset(entity: PasswordResetRequestEntity) = PasswordReset(
        id = checkNotNull(entity.id),
        accountId = entity.accountId?.let(::AccountId),
        requestedAt = entity.requestedAt,
        sentAt = entity.sentAt,
        discardedAt = entity.discardedAt,
        replacedAt = entity.replacedAt,
        usedAt = entity.usedAt,
        permissionExpiresAt = entity.permissionExpiresAt,
    )
}

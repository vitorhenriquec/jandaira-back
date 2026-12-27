package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.MAXIMUM_CODE_FAILURES
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

// O PostgreSQL compara UUIDs byte a byte; no UUIDv7, isso é a ordem do tempo.
private val NEWEST_FIRST = Sort.descending("id")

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
    private val lock: AttemptLock,
) : PasswordResetRequests {
    override fun lockUntilCommit(email: String) = lock.lockUntilCommit(hmac.of(email))

    // Sempre a rede antes do e-mail, como em PanacheFailedSignIns, que usa os mesmos HMACs.
    override fun lockUntilCommit(email: String, network: ClientNetwork) =
        lock.lockUntilCommit(hmac.of(network), hmac.of(email))

    override fun latestOf(email: String, count: Int) = latest(count, "emailHmac = ?1", hmac.of(email))

    override fun latestOf(network: ClientNetwork, count: Int) = latest(count, "networkHmac = ?1", hmac.of(network))

    private fun latest(count: Int, condition: String, value: ByteArray): List<Instant> =
        entities.find(condition, NEWEST_FIRST, value).project(RequestedAt::class.java).page(0, count).list()
            .map { it.requestedAt }

    @Transactional
    override fun add(email: String, network: ClientNetwork, account: AccountId?, requestedAt: Instant): UUID {
        val entity = PasswordResetRequestEntity(hmac.of(email), hmac.of(network), account?.value, requestedAt)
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

    // Só o código que acabou de sair, e só se nenhum mais novo o trocou durante o envio. Muda mais de uma linha do
    // e-mail: sem a trava, um código conferido ao mesmo tempo poderia esperar por este, e este por ele, para sempre.
    @Transactional
    override fun markSent(request: UUID, codeHash: ResetCodeHash, sentAt: Instant) {
        val emailHmac = emailHmacWhere("id = ?1", request) ?: return
        lock.lockUntilCommit(emailHmac)
        val sent = entities.update(
            "sentAt = ?1 where id = ?2 and codeHmac = ?3 and sentAt is null and replacedAt is null",
            sentAt, request, codeHash.bytes,
        )
        if (sent == 0) return
        entities.update(
            "replacedAt = ?1 where emailHmac = ?2 and id < ?3 and $NOT_USED_NOR_REPLACED",
            sentAt, emailHmac, request,
        )
    }

    override fun findLatest(email: String): PasswordReset? =
        entities.find("emailHmac = ?1", NEWEST_FIRST, hmac.of(email)).firstResult()?.let(::toPasswordReset)

    // Um update só desta coluna: gravar a linha inteira poderia desfazer o que o worker marcou enquanto isso.
    @Transactional
    override fun countFailure(email: String, latest: UUID) {
        entities.update(
            "failedAttempts = failedAttempts + 1 where emailHmac = ?1 and failedAttempts < ?2 " +
                "and (id = ?3 or ($NOT_USED_NOR_REPLACED))",
            hmac.of(email), MAXIMUM_CODE_FAILURES, latest,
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

    // Muda mais de uma linha do e-mail: a mesma trava de quem confere, pelo mesmo motivo de markSent.
    @Transactional
    override fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): UUID? {
        val emailHmac = emailHmacWhere("permissionHash = ?1", permissionHash.bytes) ?: return null
        lock.lockUntilCommit(emailHmac)
        if (entities.update("usedAt = ?2 where $VALID_PERMISSION", permissionHash.bytes, usedAt) == 0) return null
        val used = checkNotNull(entities.find("permissionHash = ?1", permissionHash.bytes).firstResult()?.id)
        entities.update(
            "replacedAt = ?1 where emailHmac = ?2 and id <> ?3 and $NOT_USED_NOR_REPLACED",
            usedAt, emailHmac, used,
        )
        return used
    }

    @Transactional
    override fun markChangeNoticeSent(request: UUID, at: Instant) {
        entities.update("changeNoticeSentAt = ?1 where id = ?2 and changeNoticeSentAt is null", at, request)
    }

    private fun emailHmacWhere(condition: String, value: Any): ByteArray? =
        entities.find(condition, value).project(EmailHmac::class.java).firstResult()?.emailHmac

    private fun toPasswordReset(entity: PasswordResetRequestEntity) = PasswordReset(
        id = checkNotNull(entity.id),
        accountId = entity.accountId?.let(::AccountId),
        requestedAt = entity.requestedAt,
        sentAt = entity.sentAt,
        discardedAt = entity.discardedAt,
        replacedAt = entity.replacedAt,
        usedAt = entity.usedAt,
        permissionExpiresAt = entity.permissionExpiresAt,
        failedAttempts = entity.failedAttempts,
        changeNoticeSentAt = entity.changeNoticeSentAt,
    )
}

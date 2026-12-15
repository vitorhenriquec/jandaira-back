package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.EmailConfirmations
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationTokenHash
import java.time.Instant
import java.util.UUID

// O PostgreSQL compara UUIDs byte a byte; no UUIDv7, isso é a ordem do tempo.
private const val SENT_FOR_THIS_OR_A_NEWER_REQUEST = "accountId = ?1 and sentAt is not null and eventId >= ?2"

/** Cada passo grava na hora, na própria transação: entre eles vem o envio, que pode demorar. */
@ApplicationScoped
class PanacheEmailConfirmations(private val entities: EmailConfirmationEntities) : EmailConfirmations {
    override fun alreadySent(account: AccountId, request: UUID) =
        entities.count(SENT_FOR_THIS_OR_A_NEWER_REQUEST, account.value, request) > 0

    // Uma linha por conta: o link novo toma o lugar do anterior, que deixa de existir.
    @Transactional
    override fun prepare(account: AccountId, request: UUID, tokenHash: ConfirmationTokenHash) {
        val confirmation = entities.findById(account.value)
            ?: EmailConfirmationEntity(account.value, request, tokenHash.bytes).also(entities::persist)
        confirmation.eventId = request
        confirmation.tokenHash = tokenHash.bytes
        confirmation.sentAt = null
        confirmation.expiresAt = null
    }

    // Só o link que acabou de sair: um outro, gravado depois, não ganha o prazo deste.
    @Transactional
    override fun markSent(account: AccountId, tokenHash: ConfirmationTokenHash, sentAt: Instant, expiresAt: Instant) {
        entities.update(
            "sentAt = ?1, expiresAt = ?2 where accountId = ?3 and tokenHash = ?4",
            sentAt, expiresAt, account.value, tokenHash.bytes,
        )
    }
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.EmailConfirmations
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationTokenHash
import java.time.Instant
import java.util.UUID

// O PostgreSQL compara UUIDs byte a byte; no UUIDv7, isso é a ordem do tempo. Um pedido mais novo, enviado ou não,
// também basta: o mais velho não pode tomar o lugar dele.
private const val SENT_OR_SUPERSEDED =
    "accountId = ?1 and (eventId > ?2 or (eventId = ?2 and sentAt is not null))"

private const val VALID_LINK = "tokenHash = ?1 and usedAt is null and expiresAt > ?2"

/** Cada passo grava na hora, na própria transação: entre eles vem o envio, que pode demorar. */
@ApplicationScoped
class PanacheEmailConfirmations(private val entities: EmailConfirmationEntities) : EmailConfirmations {
    override fun alreadySent(account: AccountId, request: UUID) =
        entities.count(SENT_OR_SUPERSEDED, account.value, request) > 0

    // Uma linha por conta: o link novo toma o lugar do anterior, que deixa de existir.
    @Transactional
    override fun prepare(account: AccountId, request: UUID, tokenHash: ConfirmationTokenHash) {
        val confirmation = entities.findById(account.value)
            ?: EmailConfirmationEntity(account.value, request, tokenHash.bytes).also(entities::persist)
        confirmation.eventId = request
        confirmation.tokenHash = tokenHash.bytes
        confirmation.sentAt = null
        confirmation.expiresAt = null
        confirmation.usedAt = null
    }

    // Só o link que acabou de sair: um outro, gravado depois, não ganha o prazo deste.
    @Transactional
    override fun markSent(account: AccountId, tokenHash: ConfirmationTokenHash, sentAt: Instant, expiresAt: Instant) {
        entities.update(
            "sentAt = ?1, expiresAt = ?2 where accountId = ?3 and tokenHash = ?4",
            sentAt, expiresAt, account.value, tokenHash.bytes,
        )
    }

    // Prazo nulo é link nunca enviado; "agora" igual ao prazo já é tarde. Uma busca pelo índice, em todos os casos.
    override fun findValid(tokenHash: ConfirmationTokenHash, now: Instant): AccountId? =
        entities.find(VALID_LINK, tokenHash.bytes, now).firstResult()?.let { AccountId(it.accountId) }

    // A mesma condição dentro do update: de dois toques ao mesmo tempo, só um muda a linha.
    override fun markUsed(tokenHash: ConfirmationTokenHash, usedAt: Instant): Boolean =
        entities.update("usedAt = ?2 where $VALID_LINK", tokenHash.bytes, usedAt) > 0
}

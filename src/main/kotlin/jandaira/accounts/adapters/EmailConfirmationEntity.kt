package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

/** Linha de `accounts.email_confirmations`: o link de uma conta, só com o resumo do código. */
@Entity
@Table(schema = "accounts", name = "email_confirmations")
class EmailConfirmationEntity(
    @Id @Column(name = "account_id") var accountId: UUID,
    @Column(name = "event_id") var eventId: UUID,
    @Column(name = "token_hash") var tokenHash: ByteArray,
) {
    @Column(name = "sent_at")
    var sentAt: Instant? = null

    @Column(name = "expires_at")
    var expiresAt: Instant? = null

    /** Nulo até o link ser usado: ele vale uma vez só. */
    @Column(name = "used_at")
    var usedAt: Instant? = null
}

@ApplicationScoped
class EmailConfirmationEntities : PanacheRepositoryBase<EmailConfirmationEntity, UUID>

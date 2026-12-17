package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.UuidGenerator
import java.time.Instant
import java.util.UUID

/** Linha de `accounts.password_reset_requests`. O e-mail e o código só chegam aqui como HMAC. */
@Entity
@Table(schema = "accounts", name = "password_reset_requests")
class PasswordResetRequestEntity(
    @Column(name = "email_hmac") var emailHmac: ByteArray,
    @Column(name = "account_id") var accountId: UUID?,
    @Column(name = "requested_at") var requestedAt: Instant,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null

    @Column(name = "code_hmac")
    var codeHmac: ByteArray? = null

    @Column(name = "sent_at")
    var sentAt: Instant? = null

    @Column(name = "discarded_at")
    var discardedAt: Instant? = null

    @Column(name = "replaced_at")
    var replacedAt: Instant? = null

    @Column(name = "used_at")
    var usedAt: Instant? = null

    @Column(name = "permission_hash")
    var permissionHash: ByteArray? = null

    @Column(name = "permission_expires_at")
    var permissionExpiresAt: Instant? = null
}

@ApplicationScoped
class PasswordResetRequestEntities : PanacheRepositoryBase<PasswordResetRequestEntity, UUID>

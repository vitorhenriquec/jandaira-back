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

/** Linha de `accounts.password_reset_requests`. O e-mail, a rede e o código só chegam aqui como HMAC. */
@Entity
@Table(schema = "accounts", name = "password_reset_requests")
class PasswordResetRequestEntity(
    // Nulo só no pedido com mais de 24 horas que ainda espera o aviso da troca: a limpeza tira dele os HMACs.
    @Column(name = "email_hmac") var emailHmac: ByteArray?,
    // Nula também nos pedidos gravados antes do limite por rede.
    @Column(name = "network_hmac") var networkHmac: ByteArray?,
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

    @Column(name = "failed_attempts")
    var failedAttempts: Int = 0

    @Column(name = "change_notice_sent_at")
    var changeNoticeSentAt: Instant? = null
}

/** Só o HMAC do e-mail, para travar antes de ler o resto da linha. */
class EmailHmac(val emailHmac: ByteArray?)

@ApplicationScoped
class PasswordResetRequestEntities : PanacheRepositoryBase<PasswordResetRequestEntity, UUID>

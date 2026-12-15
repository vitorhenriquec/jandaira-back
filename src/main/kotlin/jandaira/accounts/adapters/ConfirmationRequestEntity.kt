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

/** Linha de `accounts.confirmation_requests`. O e-mail só chega aqui como HMAC. */
@Entity
@Table(schema = "accounts", name = "confirmation_requests")
class ConfirmationRequestEntity(
    @Column(name = "email_hmac") var emailHmac: ByteArray,
    @Column(name = "requested_at") var requestedAt: Instant,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null
}

/** Só o momento do pedido, que é tudo o que a contagem lê. */
class RequestedAt(val requestedAt: Instant)

@ApplicationScoped
class ConfirmationRequestEntities : PanacheRepositoryBase<ConfirmationRequestEntity, UUID>

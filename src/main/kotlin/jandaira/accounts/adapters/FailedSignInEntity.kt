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

/** Linha de `accounts.failed_sign_ins`. E-mail e rede só chegam aqui como HMAC. */
@Entity
@Table(schema = "accounts", name = "failed_sign_ins")
class FailedSignInEntity(
    @Column(name = "network_hmac") var networkHmac: ByteArray,
    @Column(name = "email_hmac") var emailHmac: ByteArray?,
    @Column(name = "failed_at") var failedAt: Instant,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null
}

/** Só o momento do erro, que é tudo o que a contagem lê. */
class FailedAt(val failedAt: Instant)

@ApplicationScoped
class FailedSignInEntities : PanacheRepositoryBase<FailedSignInEntity, UUID>

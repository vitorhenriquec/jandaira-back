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

/** Linha de `accounts.counted_sign_ups`. A rede só chega aqui como HMAC. */
@Entity
@Table(schema = "accounts", name = "counted_sign_ups")
class CountedSignUpEntity(
    @Column(name = "network_hmac") var networkHmac: ByteArray,
    @Column(name = "outcome") var outcome: String,
    @Column(name = "counted_at") var countedAt: Instant,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null
}

/** Só o momento do cadastro, que é tudo o que a contagem lê. */
class CountedAt(val countedAt: Instant)

@ApplicationScoped
class CountedSignUpEntities : PanacheRepositoryBase<CountedSignUpEntity, UUID>

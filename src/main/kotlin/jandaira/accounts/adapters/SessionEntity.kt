package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.io.Serializable
import java.time.Instant

/** Linha de `accounts.sessions`: o resumo do código do cookie, a conta que ele abre e o último uso anotado. */
@Entity
@Table(schema = "accounts", name = "sessions")
class SessionEntity(
    @Id @Column(name = "token_hash") var tokenHash: ByteArray,
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "account_id") var account: AccountEntity,
    @Column(name = "last_used_at") var lastUsedAt: Instant,
)

// O id é um ByteArray, mas o código que o Panache gera não aceita vetor nem Any como tipo do id.
@ApplicationScoped
class SessionEntities : PanacheRepositoryBase<SessionEntity, Serializable>

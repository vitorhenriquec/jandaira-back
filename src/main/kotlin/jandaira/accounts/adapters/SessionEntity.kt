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

/** Linha de `accounts.sessions`: o resumo do código do cookie e a conta que ele abre. */
@Entity
@Table(schema = "accounts", name = "sessions")
class SessionEntity(
    @Id @Column(name = "token_hash") var tokenHash: ByteArray,
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "account_id") var account: AccountEntity,
)

// O id é um ByteArray, mas o código que o Panache gera não aceita vetor nem Any como tipo do id.
@ApplicationScoped
class SessionEntities : PanacheRepositoryBase<SessionEntity, Serializable>

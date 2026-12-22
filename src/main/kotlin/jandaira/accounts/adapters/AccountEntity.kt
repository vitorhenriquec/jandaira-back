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

/** Linha de `accounts.accounts`. Só os adaptadores a conhecem; o resto do código usa `Account`. */
@Entity
@Table(schema = "accounts", name = "accounts")
class AccountEntity(
    @Column(name = "name") var name: String,
    @Column(name = "email") var email: String,
    @Column(name = "password_hash") var passwordHash: String,
) {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id")
    var id: UUID? = null

    /** Nulo enquanto a pessoa não confirma o e-mail pelo link. */
    @Column(name = "email_confirmed_at")
    var emailConfirmedAt: Instant? = null

    /** O nome de um `Role`, ou nulo para a conta sem papel. */
    @Column(name = "role")
    var role: String? = null

    /** Senhas erradas seguidas, de qualquer rede. Só muda por update direto, para dois erros juntos não virarem um. */
    @Column(name = "failed_password_checks")
    var failedPasswordChecks: Int = 0

    /** Quem grava é o banco, pelo DEFAULT da coluna. Aqui só serve para ordenar a lista de usuários. */
    @Column(name = "created_at", insertable = false, updatable = false)
    var createdAt: Instant? = null
}

@ApplicationScoped
class AccountEntities : PanacheRepositoryBase<AccountEntity, UUID>

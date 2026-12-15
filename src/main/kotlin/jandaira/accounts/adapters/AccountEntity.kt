package jandaira.accounts.adapters

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID

/** Linha de `accounts.accounts`. Só os adaptadores a conhecem; o resto do código usa `Account`. */
@Entity
@Table(schema = "accounts", name = "accounts")
class AccountEntity(
    @Column(name = "name") var name: String,
    @Column(name = "email") var email: String,
    @Column(name = "password_hash") var passwordHash: String,
) {
    // Gerado pelo DEFAULT uuidv7() da tabela: a conta só é gravada pelo INSERT de PanacheAccounts.
    @Id
    @Column(name = "id")
    var id: UUID? = null
}

@ApplicationScoped
class AccountEntities : PanacheRepositoryBase<AccountEntity, UUID>

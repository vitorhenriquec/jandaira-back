package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Role
import java.time.Instant

// Com ON CONFLICT, o e-mail repetido não vira erro do banco, que o escreveria no log. O Hibernate o traduz para o PostgreSQL.
private const val INSERT_ACCOUNT = """
    insert into AccountEntity (name, email, passwordHash) values (:name, :email, :passwordHash)
    on conflict (email) do nothing
"""

@ApplicationScoped
class PanacheAccounts(private val entities: AccountEntities) : Accounts {
    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? {
        val inserted = entities.getSession().createMutationQuery(INSERT_ACCOUNT)
            .setParameter("name", name.value)
            .setParameter("email", email.value)
            .setParameter("passwordHash", passwordHash.encoded)
            .execute()
        // O HQL não tem RETURNING: o id gerado pelo Hibernate é lido depois.
        return if (inserted == 0) null else findByEmail(email)?.id
    }

    override fun findByEmail(email: Email): Account? =
        entities.find("email = ?1", email.value).firstResult()?.let(::toAccount)

    override fun find(account: AccountId): AccountContact? =
        entities.findById(account.value)?.let { AccountContact(it.name, it.email) }

    override fun confirmEmail(account: AccountId, confirmedAt: Instant) {
        entities.update("emailConfirmedAt = ?1 where id = ?2 and emailConfirmedAt is null", confirmedAt, account.value)
    }

    override fun changePassword(account: AccountId, passwordHash: PasswordHash) {
        entities.update("passwordHash = ?1 where id = ?2", passwordHash.encoded, account.value)
    }

    override fun changeRole(account: AccountId, from: Role?, to: Role): Boolean {
        // Na disputa, o PostgreSQL confere a condição de novo depois da troca do outro pedido, que já não vale.
        val changed = if (from == null) {
            entities.update("role = ?1 where id = ?2 and role is null", to.name, account.value)
        } else {
            entities.update("role = ?1 where id = ?2 and role = ?3", to.name, account.value, from.name)
        }
        return changed == 1
    }

    private fun toAccount(entity: AccountEntity) = Account(
        AccountId(checkNotNull(entity.id)), entity.name, entity.email, PasswordHash(entity.passwordHash),
        isEmailConfirmed = entity.emailConfirmedAt != null,
        role = entity.role?.let(Role::valueOf),
    )
}

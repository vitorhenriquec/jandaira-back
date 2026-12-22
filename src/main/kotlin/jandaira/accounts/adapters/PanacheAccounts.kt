package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.LockModeType
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.MAXIMUM_PASSWORD_FAILURES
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

    override fun read(account: AccountId): Account? = entities.findById(account.value)?.let(::toAccount)

    // A trava vai na própria consulta: travar depois de ler deixaria passar uma troca entre as duas.
    override fun lock(account: AccountId): Account? = lockWhere("id = ?1", account.value)

    override fun lock(email: Email): Account? = lockWhere("email = ?1", email.value)

    // Uma consulta só: em duas, uma conta recém-promovida seria travada em ordens diferentes por dois pedidos.
    override fun lockWithAdministrators(account: AccountId): List<Account> =
        entities.find("role = ?1 or id = ?2 order by id", Role.ADMINISTRATOR.name, account.value)
            .withLock(LockModeType.PESSIMISTIC_WRITE).list().map(::toAccount)

    override fun countAdministrators(): Long = entities.count("role = ?1", Role.ADMINISTRATOR.name)

    private fun lockWhere(condition: String, value: Any): Account? =
        entities.find(condition, value).withLock(LockModeType.PESSIMISTIC_WRITE).firstResult()?.let(::toAccount)

    override fun confirmEmail(account: AccountId, confirmedAt: Instant) {
        entities.update("emailConfirmedAt = ?1 where id = ?2 and emailConfirmedAt is null", confirmedAt, account.value)
    }

    override fun changePassword(account: AccountId, passwordHash: PasswordHash) {
        entities.update("passwordHash = ?1, failedPasswordChecks = 0 where id = ?2", passwordHash.encoded, account.value)
    }

    override fun countWrongPassword(email: Email) {
        entities.update("failedPasswordChecks = failedPasswordChecks + 1 where email = ?1", email.value)
    }

    // Decide e zera num update só: ler antes deixaria passar um erro ou uma troca de senha entre os dois.
    override fun acceptPassword(email: Email, verified: PasswordHash): Boolean = entities.update(
        "failedPasswordChecks = 0 where email = ?1 and passwordHash = ?2 and failedPasswordChecks < ?3",
        email.value, verified.encoded, MAXIMUM_PASSWORD_FAILURES,
    ) > 0

    override fun changeRole(account: AccountId, to: Role?) {
        // O Panache não aceita parâmetro nulo.
        if (to == null) entities.update("role = null where id = ?1", account.value)
        else entities.update("role = ?1 where id = ?2", to.name, account.value)
    }

    private fun toAccount(entity: AccountEntity) = Account(
        AccountId(checkNotNull(entity.id)), entity.name, entity.email, PasswordHash(entity.passwordHash),
        isEmailConfirmed = entity.emailConfirmedAt != null,
        role = entity.role?.let(Role::valueOf),
    )
}

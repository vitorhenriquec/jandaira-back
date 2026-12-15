package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import java.util.UUID

// SQL nativo, e não persist: com ON CONFLICT, o e-mail repetido não vira erro do banco, que o escreveria no log.
private const val INSERT_ACCOUNT = """
    INSERT INTO accounts.accounts (name, email, password_hash) VALUES (?1, ?2, ?3)
    ON CONFLICT (email) DO NOTHING RETURNING id
"""

@ApplicationScoped
class PanacheAccounts(private val entities: AccountEntities) : Accounts {
    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? =
        entities.getEntityManager().createNativeQuery(INSERT_ACCOUNT, UUID::class.java)
            .setParameter(1, name.value)
            .setParameter(2, email.value)
            .setParameter(3, passwordHash.encoded)
            .resultList.firstOrNull()?.let(::AccountId)

    override fun findByEmail(email: Email): Account? =
        entities.find("email = ?1", email.value).firstResult()?.let(::toAccount)

    private fun toAccount(entity: AccountEntity) =
        Account(AccountId(checkNotNull(entity.id)), entity.name, PasswordHash(entity.passwordHash))
}

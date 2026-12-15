package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.PersistenceException
import jandaira.accounts.application.Accounts
import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import org.hibernate.exception.ConstraintViolationException

// Nome que o PostgreSQL dá à regra UNIQUE do e-mail, em V2__accounts_and_sessions.sql.
private const val UNIQUE_EMAIL = "accounts_email_key"

@ApplicationScoped
class PanacheAccounts(private val entities: AccountEntities) : Accounts {
    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? {
        if (findEntity(email) != null) return null
        val entity = AccountEntity(name.value, email.value, passwordHash.encoded)
        try {
            // Grava já, e não no fim da transação, para a recusa do banco chegar aqui.
            entities.persistAndFlush(entity)
        } catch (failure: PersistenceException) {
            // Dois cadastros juntos: o outro gravou entre a consulta e a gravação. A transação será desfeita.
            if (isRepeatedEmail(failure)) return null
            throw failure
        }
        return AccountId(checkNotNull(entity.id))
    }

    override fun findByEmail(email: Email): Account? = findEntity(email)?.let(::toAccount)

    private fun findEntity(email: Email) = entities.find("email = ?1", email.value).firstResult()

    private fun isRepeatedEmail(failure: Throwable) = generateSequence(failure) { it.cause }
        .filterIsInstance<ConstraintViolationException>()
        .any { it.constraintName == UNIQUE_EMAIL }

    private fun toAccount(entity: AccountEntity) =
        Account(AccountId(checkNotNull(entity.id)), entity.name, PasswordHash(entity.passwordHash))
}

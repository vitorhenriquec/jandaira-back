package jandaira.accounts.application

import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash
import java.util.UUID

class InMemoryAccounts : Accounts {
    val byEmail = mutableMapOf<String, Account>()

    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? {
        if (email.value in byEmail) return null
        return AccountId(UUID.randomUUID()).also { byEmail[email.value] = Account(it, name.value, passwordHash) }
    }

    override fun findByEmail(email: Email): Account? = byEmail[email.value]
}

class InMemorySessions : Sessions {
    /** Conta de cada sessão aberta, pelo código dela. */
    val open = mutableMapOf<String, AccountId>()

    override fun open(account: AccountId, tokenHash: SessionTokenHash) {
        open[String(tokenHash.bytes)] = account
    }

    override fun find(tokenHash: SessionTokenHash): Session? = null

    override fun close(tokenHash: SessionTokenHash) {
        open.remove(String(tokenHash.bytes))
    }
}

/** O resumo é a própria senha ao contrário; o que importa aqui é contar os cálculos. */
class CountingPasswordHasher : PasswordHasher {
    var count = 0

    override val decoyHash = PasswordHash("ninguém")

    override fun hash(password: Password) = calculate(password.toByteArray())

    override fun matches(attempt: PasswordAttempt, hash: PasswordHash) =
        calculate(attempt.toByteArray()).encoded == hash.encoded

    private fun calculate(password: ByteArray): PasswordHash {
        count++
        return PasswordHash(String(password).reversed())
    }
}

/** Códigos "token-1", "token-2"... O resumo é o próprio código. */
class NumberedSessionTokens : SessionTokens {
    private var last = 0

    override fun generate() = SessionToken("token-${++last}")

    override fun hash(token: SessionToken) = SessionTokenHash(token.value.toByteArray())
}

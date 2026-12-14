package jandaira.accounts.application

import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class CreateAccountTest {
    private val accounts = InMemoryAccounts()
    private val sessions = InMemorySessions()
    private val passwordHasher = CountingPasswordHasher()
    private val createAccount = CreateAccount(accounts, sessions, passwordHasher, FixedSessionTokens)

    @Test
    fun `creates the account and opens its session`() {
        val result = createAccount.execute(" Ana ", "Ana@Exemplo.com", "Bola#73fim") as AccountCreation.Created

        assertEquals("Ana", result.accountName)
        assertEquals("token", result.sessionToken.value)
        assertEquals(setOf("ana@exemplo.com"), accounts.byEmail.keys)
        assertEquals(accounts.byEmail.values.toList(), sessions.opened)
    }

    @Test
    fun `reports the problems of every field at once and creates nothing`() {
        val result = createAccount.execute("", "ana", "") as AccountCreation.Refused

        assertEquals(
            listOf(
                Violation(AccountField.NAME, ViolationCode.REQUIRED),
                Violation(AccountField.EMAIL, ViolationCode.INCOMPLETE),
                Violation(AccountField.PASSWORD, ViolationCode.REQUIRED),
            ),
            result.violations,
        )
        assertTrue(accounts.byEmail.isEmpty())
        assertEquals(0, passwordHasher.count, "calcular o resumo é caro; dado ruim não deve chegar lá")
    }

    @Test
    fun `an e-mail that already has an account opens no session`() {
        createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim")

        val result = createAccount.execute("Outra Ana", "ANA@exemplo.com ", "Aa#73bcdef")

        assertEquals(AccountCreation.EmailAlreadyUsed, result)
        assertEquals(1, sessions.opened.size)
    }
}

private class InMemoryAccounts : Accounts {
    val byEmail = mutableMapOf<String, AccountId>()

    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? {
        if (email.value in byEmail) return null
        return AccountId(UUID.randomUUID()).also { byEmail[email.value] = it }
    }
}

private class InMemorySessions : Sessions {
    val opened = mutableListOf<AccountId>()

    override fun open(account: AccountId, tokenHash: SessionTokenHash) {
        opened += account
    }

    override fun accountNameOf(tokenHash: SessionTokenHash): String? = null

    override fun close(tokenHash: SessionTokenHash) = Unit
}

private class CountingPasswordHasher : PasswordHasher {
    var count = 0

    override fun hash(password: Password): PasswordHash {
        count++
        return PasswordHash("hash")
    }
}

private object FixedSessionTokens : SessionTokens {
    override fun generate() = SessionToken("token")
    override fun hash(token: SessionToken) = SessionTokenHash(byteArrayOf(1))
}

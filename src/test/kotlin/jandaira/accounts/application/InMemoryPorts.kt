package jandaira.accounts.application

import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.MAXIMUM_PASSWORD_FAILURES
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.RecordedRoleChange
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.RoleChange
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash
import java.time.Instant
import java.util.UUID

class InMemoryAccounts : Accounts {
    val byEmail = mutableMapOf<String, Account>()

    /** Quando cada conta confirmou o e-mail. */
    val emailConfirmedAt = mutableMapOf<AccountId, Instant>()

    /** O papel de cada conta que tem um. */
    val roles = mutableMapOf<AccountId, Role>()

    /** Senhas erradas seguidas de cada conta, pelo e-mail. */
    val failedPasswordChecks = mutableMapOf<String, Int>()

    /** Roda logo antes de cada trava, como outro pedido que termina enquanto este espera. */
    var beforeLocking: () -> Unit = {}

    override fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId? {
        if (email.value in byEmail) return null
        return AccountId(UUID.randomUUID()).also {
            byEmail[email.value] = Account(it, name.value, email.value, passwordHash, isEmailConfirmed = false)
        }
    }

    override fun findByEmail(email: Email): Account? = byEmail[email.value]?.let(::asNow)

    private fun asNow(stored: Account) = stored.run {
        Account(id, name, email, passwordHash, id in emailConfirmedAt, roles[id])
    }

    override fun find(account: AccountId): AccountContact? =
        byEmail.entries.firstOrNull { it.value.id == account }?.let { AccountContact(it.value.name, it.key) }

    override fun read(account: AccountId): Account? =
        byEmail.entries.firstOrNull { it.value.id == account }?.let { asNow(it.value) }

    override fun lock(account: AccountId): Account? {
        beforeLocking()
        return read(account)
    }

    override fun lock(email: Email): Account? {
        beforeLocking()
        return findByEmail(email)
    }

    override fun lockWithAdministrators(account: AccountId): List<Account> {
        beforeLocking()
        return byEmail.values.map(::asNow).filter { it.role == Role.ADMINISTRATOR || it.id == account }.sortedBy { it.id.value }
    }

    override fun countAdministrators() = roles.values.count { it == Role.ADMINISTRATOR }.toLong()

    override fun confirmEmail(account: AccountId, confirmedAt: Instant) {
        emailConfirmedAt.putIfAbsent(account, confirmedAt)
    }

    override fun changePassword(account: AccountId, passwordHash: PasswordHash) {
        val (email, stored) = byEmail.entries.first { it.value.id == account }.toPair()
        byEmail[email] = Account(stored.id, stored.name, stored.email, passwordHash, stored.isEmailConfirmed, stored.role)
        failedPasswordChecks.remove(email)
    }

    override fun countWrongPassword(email: Email) {
        if (email.value in byEmail) failedPasswordChecks.merge(email.value, 1, Int::plus)
    }

    override fun acceptPassword(email: Email, verified: PasswordHash): Boolean {
        val isCurrent = byEmail[email.value]?.passwordHash?.encoded == verified.encoded
        val isAccepted = isCurrent && failedPasswordChecks.getOrDefault(email.value, 0) < MAXIMUM_PASSWORD_FAILURES
        if (isAccepted) failedPasswordChecks.remove(email.value)
        return isAccepted
    }

    override fun changeRole(account: AccountId, to: Role?) {
        if (to == null) roles.remove(account) else roles[account] = to
    }
}

class InMemoryRoleHistory : RoleHistory {
    /** Da mais velha para a mais nova. */
    val recorded = mutableListOf<RecordedRoleChange>()
    val changes get() = recorded.map { it.change }

    override fun add(change: RoleChange): UUID {
        val id = requestAt(recorded.size + 1L)
        recorded += RecordedRoleChange(id, change)
        return id
    }

    override fun find(change: UUID) = recorded.firstOrNull { it.id == change }

    override fun latestOf(account: AccountId, count: Int) =
        recorded.filter { it.change.account == account }.reversed().take(count)
}

class InMemoryAccountEvents : AccountEvents {
    val confirmationsRequested = mutableListOf<AccountId>()
    val passwordResetsRequested = mutableListOf<UUID>()

    override fun confirmationRequested(account: AccountId) {
        confirmationsRequested += account
    }

    override fun passwordResetRequested(request: UUID) {
        passwordResetsRequested += request
    }

    /** A linha do histórico e o administrador de cada papel dado. */
    val rolesGranted = mutableListOf<Pair<UUID, AccountId>>()

    override fun roleGranted(change: UUID, author: AccountId) {
        rolesGranted += change to author
    }

    /** O pedido de código e a conta de cada senha trocada. */
    val passwordsChanged = mutableListOf<Pair<UUID, AccountId>>()

    override fun passwordChanged(request: UUID, account: AccountId) {
        passwordsChanged += request to account
    }
}

class InMemorySessions : Sessions {
    /** Conta de cada sessão aberta, pelo código dela. */
    val open = mutableMapOf<String, AccountId>()

    /** O uso anotado em cada sessão, na ordem: o da abertura e os seguintes. */
    val uses = mutableListOf<Pair<String, Instant>>()

    override fun open(account: AccountId, tokenHash: SessionTokenHash, at: Instant) {
        open[String(tokenHash.bytes)] = account
        noteUse(tokenHash, at)
    }

    override fun find(tokenHash: SessionTokenHash): Session? = null

    override fun noteUse(tokenHash: SessionTokenHash, at: Instant) {
        uses += String(tokenHash.bytes) to at
    }

    override fun close(tokenHash: SessionTokenHash) {
        open.remove(String(tokenHash.bytes))
    }

    override fun closeAllOf(account: AccountId) {
        open.values.removeIf { it == account }
    }
}

/** Um navegador só com uma conta aberta, a de [session]. */
class OneSession(
    private val token: SessionToken,
    private val session: Session,
    others: InMemorySessions = InMemorySessions(),
) : Sessions by others {
    override fun find(tokenHash: SessionTokenHash): Session? =
        session.takeIf { String(tokenHash.bytes) == token.value }
}

/** O resumo é a própria senha ao contrário; o que importa aqui é contar os cálculos. */
class CountingPasswordHasher : PasswordHasher {
    var count = 0

    /** Roda durante cada conferência, como outro pedido que termina enquanto este calcula. */
    var whileMatching: () -> Unit = {}

    override val decoyHash = PasswordHash("ninguém")

    override fun hash(password: Password) = calculate(password.toByteArray())

    override fun matches(attempt: PasswordAttempt, hash: PasswordHash): Boolean {
        whileMatching()
        return calculate(attempt.toByteArray()).encoded == hash.encoded
    }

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

class InMemoryFailedSignIns : FailedSignIns {
    private class Failure(var email: String?, val network: List<Byte>, val at: Instant)

    private val failures = mutableListOf<Failure>()

    /** Conferir a espera sem esta trava deixaria passar pedidos simultâneos. */
    var locks = 0

    val size get() = failures.size

    override fun lockUntilCommit(email: String, network: ClientNetwork) {
        locks++
    }

    override fun latestOf(network: ClientNetwork, count: Int) =
        latest(count) { it.network == network.prefix.toList() }

    override fun latestOf(email: String, network: ClientNetwork, count: Int) =
        latest(count) { it.network == network.prefix.toList() && it.email == email }

    private fun latest(count: Int, isCounted: (Failure) -> Boolean) =
        failures.filter(isCounted).map { it.at }.sortedDescending().take(count)

    override fun add(email: String, network: ClientNetwork, at: Instant) {
        failures += Failure(email, network.prefix.toList(), at)
    }

    override fun forget(email: String) = failures.filter { it.email == email }.forEach { it.email = null }
}

class InMemoryCountedSignUps : CountedSignUps {
    private class Row(val network: List<Byte>, val outcome: CountedSignUp, val at: Instant)

    private val rows = mutableListOf<Row>()

    /** O que foi travado e lido, na ordem: na conclusão, a trava vem antes da leitura. */
    val calls = mutableListOf<String>()

    val outcomes get() = rows.map { it.outcome }

    override fun lockUntilCommit(network: ClientNetwork) {
        calls += "lock"
    }

    override fun latestOf(network: ClientNetwork, outcome: CountedSignUp, count: Int): List<Instant> {
        calls += "read $outcome"
        return rows.filter { it.network == network.prefix.toList() && it.outcome == outcome }.map { it.at }
            .sortedDescending().take(count)
    }

    override fun add(network: ClientNetwork, outcome: CountedSignUp, at: Instant) {
        rows += Row(network.prefix.toList(), outcome, at)
    }
}

class InMemoryConfirmationRequests : ConfirmationRequests {
    /** Momentos dos pedidos de cada e-mail, na ordem em que chegaram. */
    val byEmail = mutableMapOf<String, MutableList<Instant>>()

    /** Conferir a espera sem esta trava deixaria passar pedidos simultâneos. */
    var locks = 0

    override fun lockUntilCommit(email: String) {
        locks++
    }

    override fun latestOf(email: String, count: Int) = byEmail[email].orEmpty().sortedDescending().take(count)

    override fun add(email: String, at: Instant) {
        byEmail.getOrPut(email) { mutableListOf() } += at
    }
}

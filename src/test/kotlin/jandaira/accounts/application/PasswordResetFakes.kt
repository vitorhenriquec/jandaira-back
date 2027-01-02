package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.MAXIMUM_CODE_FAILURES
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

/** Uma rede qualquer, para os testes em que ela não importa. */
val SCHOOL_NETWORK = ClientNetwork(byteArrayOf(10, 0, 0, 1))

/** Os pedidos como o PostgreSQL os guarda, com as mesmas condições dos updates de PanachePasswordResetRequests. */
class InMemoryPasswordResetRequests : PasswordResetRequests {
    class Row(
        val id: UUID,
        val email: String,
        val network: ClientNetwork,
        val account: AccountId?,
        val requestedAt: Instant,
    ) {
        var failedAttempts = 0
        var codeHash: String? = null
        var sentAt: Instant? = null
        var discardedAt: Instant? = null
        var replacedAt: Instant? = null
        var usedAt: Instant? = null
        var permissionHash: String? = null
        var permissionExpiresAt: Instant? = null
        var changeNoticeSentAt: Instant? = null

        val isNotUsedNorReplaced get() = usedAt == null && replacedAt == null

        fun toPasswordReset() = PasswordReset(
            id, account, requestedAt, sentAt, discardedAt, replacedAt, usedAt, permissionExpiresAt, failedAttempts,
            changeNoticeSentAt,
        )
    }

    /** Na ordem dos pedidos, que é a dos ids. */
    val rows = mutableListOf<Row>()
    private var last = 0L

    fun row(id: UUID) = rows.single { it.id == id }

    /** O que foi travado e lido, na ordem: a trava vem antes de qualquer leitura. */
    val calls = mutableListOf<String>()

    override fun lockUntilCommit(email: String) {
        calls += "lock $email"
    }

    override fun lockUntilCommit(email: String, network: ClientNetwork) {
        calls += "lock network and $email"
    }

    override fun latestOf(email: String, count: Int): List<Instant> {
        calls += "read"
        return latest(count) { it.email == email }
    }

    override fun latestOf(network: ClientNetwork, count: Int): List<Instant> {
        calls += "read"
        return latest(count) { it.network.prefix.contentEquals(network.prefix) }
    }

    private fun latest(count: Int, matches: (Row) -> Boolean) =
        rows.filter(matches).reversed().take(count).map { it.requestedAt }

    override fun add(email: String, network: ClientNetwork, account: AccountId?, requestedAt: Instant): UUID {
        val id = requestAt(++last)
        rows += Row(id, email, network, account, requestedAt)
        return id
    }

    override fun findLatest(email: String): PasswordReset? {
        calls += "read"
        return rows.lastOrNull { it.email == email }?.toPasswordReset()
    }

    override fun countFailure(email: String, latest: UUID) =
        rows.filter { it.email == email && (it.id == latest || it.isNotUsedNorReplaced) }
            .filter { it.failedAttempts < MAXIMUM_CODE_FAILURES }
            .forEach { it.failedAttempts++ }

    override fun find(request: UUID) = rows.firstOrNull { it.id == request }?.toPasswordReset()

    override fun markDiscarded(request: UUID, at: Instant) {
        row(request).run { if (discardedAt == null) discardedAt = at }
    }

    override fun prepare(request: UUID, codeHash: ResetCodeHash) {
        row(request).run { if (sentAt == null) this.codeHash = String(codeHash.bytes) }
    }

    override fun markSent(request: UUID, codeHash: ResetCodeHash, sentAt: Instant) {
        val sent = row(request)
        if (sent.codeHash != String(codeHash.bytes) || sent.sentAt != null || sent.replacedAt != null) return
        sent.sentAt = sentAt
        val older = rows.takeWhile { it !== sent }
        older.filter { it.email == sent.email && it.isNotUsedNorReplaced }.forEach { it.replacedAt = sentAt }
    }

    override fun findByCode(email: String, codeHash: ResetCodeHash) =
        rows.filter { it.email == email && it.codeHash == String(codeHash.bytes) }
            .sortedWith(compareBy<Row>({ it.sentAt == null }).thenByDescending { it.sentAt }.thenByDescending { rows.indexOf(it) })
            .firstOrNull()?.toPasswordReset()

    override fun grantPermission(request: UUID, permissionHash: ResetPermissionHash, expiresAt: Instant) {
        row(request).run {
            this.permissionHash = String(permissionHash.bytes)
            permissionExpiresAt = expiresAt
        }
    }

    override fun findByPermission(permissionHash: ResetPermissionHash) =
        rows.firstOrNull { it.permissionHash == String(permissionHash.bytes) }?.toPasswordReset()

    override fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): UUID? {
        val used = rows.firstOrNull { it.permissionHash == String(permissionHash.bytes) } ?: return null
        if (!used.toPasswordReset().permitsChange(usedAt)) return null
        used.usedAt = usedAt
        rows.filter { it !== used && it.email == used.email && it.isNotUsedNorReplaced }
            .forEach { it.replacedAt = usedAt }
        return used.id
    }

    override fun markChangeNoticeSent(request: UUID, at: Instant) {
        row(request).run { if (changeNoticeSentAt == null) changeNoticeSentAt = at }
    }
}

/** Códigos "000001", "000002"... O HMAC é o e-mail e o código, juntos, ao contrário. */
class NumberedResetCodes : ResetCodes {
    private var count = 0

    override fun generate() = ResetCode((++count).toString().padStart(6, '0'))

    override fun hash(email: String, code: ResetCode) = ResetCodeHash("$email:${code.value}".reversed().toByteArray())
}

/** Permissões "permissao-1", "permissao-2"... O resumo é a própria permissão ao contrário. */
class NumberedResetPermissions : ResetPermissions {
    private var count = 0

    override fun generate() = ResetPermission("permissao-${++count}")

    override fun hash(permission: ResetPermission) = ResetPermissionHash(permission.value.reversed().toByteArray())
}

/** Guarda as mensagens aceitas. [beforeSending] simula um envio que demora ou falha. */
class RecordingPasswordResetMailer : PasswordResetMailer {
    class Sent(val email: String, val code: String)

    val sent = mutableListOf<Sent>()
    var beforeSending: () -> Unit = {}

    override fun send(recipient: AccountContact, code: ResetCode) {
        beforeSending()
        sent += Sent(recipient.email, code.value)
    }
}

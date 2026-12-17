package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetCodeHash
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.ResetPermissionHash
import java.time.Instant
import java.util.UUID

/** Os pedidos como o PostgreSQL os guarda, com as mesmas condições dos updates de PanachePasswordResetRequests. */
class InMemoryPasswordResetRequests : PasswordResetRequests {
    class Row(val id: UUID, val email: String, val account: AccountId?, val requestedAt: Instant) {
        var codeHash: String? = null
        var sentAt: Instant? = null
        var discardedAt: Instant? = null
        var replacedAt: Instant? = null
        var usedAt: Instant? = null
        var permissionHash: String? = null
        var permissionExpiresAt: Instant? = null

        fun toPasswordReset() =
            PasswordReset(id, account, requestedAt, sentAt, discardedAt, replacedAt, usedAt, permissionExpiresAt)
    }

    /** Na ordem dos pedidos, que é a dos ids. */
    val rows = mutableListOf<Row>()
    private var last = 0L

    fun row(id: UUID) = rows.single { it.id == id }

    override fun add(email: String, account: AccountId?, requestedAt: Instant): UUID {
        val id = requestAt(++last)
        rows += Row(id, email, account, requestedAt)
        return id
    }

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
        older.filter { it.email == sent.email && it.usedAt == null && it.replacedAt == null }.forEach { it.replacedAt = sentAt }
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

    override fun markUsed(permissionHash: ResetPermissionHash, usedAt: Instant): Boolean {
        val used = rows.firstOrNull { it.permissionHash == String(permissionHash.bytes) } ?: return false
        if (!used.toPasswordReset().permitsChange(usedAt)) return false
        used.usedAt = usedAt
        rows.filter { it !== used && it.email == used.email && it.usedAt == null && it.replacedAt == null }
            .forEach { it.replacedAt = usedAt }
        return true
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

package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationToken
import jandaira.accounts.domain.ConfirmationTokenHash
import java.time.Instant
import java.util.UUID

/** Pedido criado no milissegundo [millis], com o mesmo formato de um UUIDv7, que segue a ordem do tempo. */
fun requestAt(millis: Long): UUID = UUID((millis shl 16) or 0x7000L, Long.MIN_VALUE + 1)

class InMemoryEmailConfirmations : EmailConfirmations {
    class Confirmation(val request: UUID, val tokenHash: String, var sentAt: Instant? = null, var expiresAt: Instant? = null)

    val byAccount = mutableMapOf<AccountId, Confirmation>()

    // Como o PostgreSQL: byte a byte, sem sinal.
    override fun alreadySent(account: AccountId, request: UUID): Boolean {
        val confirmation = byAccount[account] ?: return false
        val stored = unsigned(confirmation.request)
        return stored > unsigned(request) || (stored == unsigned(request) && confirmation.sentAt != null)
    }

    override fun prepare(account: AccountId, request: UUID, tokenHash: ConfirmationTokenHash) {
        byAccount[account] = Confirmation(request, String(tokenHash.bytes))
    }

    override fun markSent(account: AccountId, tokenHash: ConfirmationTokenHash, sentAt: Instant, expiresAt: Instant) {
        val confirmation = byAccount[account]?.takeIf { it.tokenHash == String(tokenHash.bytes) } ?: return
        confirmation.sentAt = sentAt
        confirmation.expiresAt = expiresAt
    }

    private fun unsigned(id: UUID) = id.mostSignificantBits.toULong() to id.leastSignificantBits.toULong()

    private operator fun Pair<ULong, ULong>.compareTo(other: Pair<ULong, ULong>) =
        compareValuesBy(this, other, { it.first }, { it.second })
}

/** Códigos "link-1", "link-2"... O resumo é o próprio código ao contrário. */
class NumberedConfirmationTokens : ConfirmationTokens {
    private var last = 0

    override fun generate() = ConfirmationToken("link-${++last}")

    override fun hash(token: ConfirmationToken) = ConfirmationTokenHash(token.value.reversed().toByteArray())
}

/** Guarda as mensagens aceitas. [beforeSending] simula um envio que demora ou falha. */
class RecordingConfirmationMailer : ConfirmationMailer {
    class Sent(val email: String, val name: String, val token: String)

    val sent = mutableListOf<Sent>()
    var beforeSending: () -> Unit = {}

    override fun send(recipient: AccountContact, token: ConfirmationToken) {
        beforeSending()
        sent += Sent(recipient.email, recipient.name, token.value)
    }
}

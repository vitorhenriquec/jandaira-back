package jandaira.accounts.domain

import java.time.Duration
import java.time.Instant

/** De quanto em quanto tempo o uso da sessão é anotado: gravar a cada pedido custaria uma escrita por leitura. */
val SESSION_USE_INTERVAL: Duration = Duration.ofHours(1)

/**
 * A sessão sai depois de 7 dias sem nenhum pedido (AD-26). A anotação pode estar até [SESSION_USE_INTERVAL] atrás do
 * último pedido, e essa folga entra no prazo: ninguém perde a conta antes dos 7 dias.
 */
val SESSION_RETENTION: Duration = Duration.ofDays(7) + SESSION_USE_INTERVAL

/** De quem é a conta aberta em um navegador, se o e-mail dela já foi confirmado e o papel que ela tem. */
class Session(
    val accountId: AccountId,
    val accountName: String,
    val accountEmail: String,
    val isEmailConfirmed: Boolean,
    val role: Role? = null,
    /** O último uso anotado. Nulo na sessão que ainda está sendo aberta. */
    private val lastUsedAt: Instant? = null,
) {
    val isAdministrator get() = role == Role.ADMINISTRATOR

    val isReviewer get() = role == Role.REVIEWER

    /** A última anotação já tem uma hora ou mais. */
    fun isUseNoteDue(now: Instant) = lastUsedAt != null && !now.isBefore(lastUsedAt + SESSION_USE_INTERVAL)

    override fun toString() = "Session(***)"
}

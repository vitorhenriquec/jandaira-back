package jandaira.accounts.application

import java.time.Instant
import java.util.UUID

/** Os avisos de papel novo já enviados, um por linha do histórico. */
interface RoleNotices {
    fun wasSent(change: UUID): Boolean

    fun markSent(change: UUID, sentAt: Instant)
}

package jandaira.accounts.adapters

import jakarta.inject.Singleton
import jandaira.accounts.domain.ATTEMPT_RETENTION
import jandaira.accounts.domain.SESSION_RETENTION
import jandaira.worker.Cleanup
import jandaira.worker.cleanInBatches
import java.time.Instant

// O aviso "Sua senha foi trocada" ainda não saiu: sem o pedido, ele se perderia.
private const val NOTICE_PENDING = "usedAt is not null and changeNoticeSentAt is null"
private const val ANY_HMAC = "emailHmac is not null or networkHmac is not null or codeHmac is not null"

@Singleton
class FailedSignInCleanup(private val entities: FailedSignInEntities) : Cleanup {
    override val dataType = "entradas erradas"

    override fun run(now: Instant) = entities.cleanInBatches("failedAt < ?1", now - ATTEMPT_RETENTION) { rows ->
        entities.delete("id in ?1", rows.map { it.id })
    }
}

@Singleton
class CountedSignUpCleanup(private val entities: CountedSignUpEntities) : Cleanup {
    override val dataType = "cadastros contados"

    override fun run(now: Instant) = entities.cleanInBatches("countedAt < ?1", now - ATTEMPT_RETENTION) { rows ->
        entities.delete("id in ?1", rows.map { it.id })
    }
}

@Singleton
class ConfirmationRequestCleanup(private val entities: ConfirmationRequestEntities) : Cleanup {
    override val dataType = "pedidos de confirmação"

    override fun run(now: Instant) = entities.cleanInBatches("requestedAt < ?1", now - ATTEMPT_RETENTION) { rows ->
        entities.delete("id in ?1", rows.map { it.id })
    }
}

@Singleton
class PasswordResetRequestCleanup(private val entities: PasswordResetRequestEntities) : Cleanup {
    override val dataType = "pedidos de código"

    override fun run(now: Instant) =
        entities.cleanInBatches("requestedAt < ?1 and not ($NOTICE_PENDING)", now - ATTEMPT_RETENTION) { rows ->
            entities.delete("id in ?1", rows.map { it.id })
        }
}

/** O pedido espera o aviso sair, mas não guarda por mais de 24 horas de quem é nem de onde veio (AD-27). */
@Singleton
class PendingNoticeHmacCleanup(private val entities: PasswordResetRequestEntities) : Cleanup {
    override val dataType = "HMACs de aviso pendente"

    override fun run(now: Instant) =
        entities.cleanInBatches("requestedAt < ?1 and $NOTICE_PENDING and ($ANY_HMAC)", now - ATTEMPT_RETENTION) { rows ->
            entities.update("emailHmac = null, networkHmac = null, codeHmac = null where id in ?1", rows.map { it.id })
        }
}

@Singleton
class SessionCleanup(private val entities: SessionEntities) : Cleanup {
    override val dataType = "sessões paradas"

    override fun run(now: Instant) = entities.cleanInBatches("lastUsedAt < ?1", now - SESSION_RETENTION) { rows ->
        entities.delete("tokenHash in ?1", rows.map { it.tokenHash })
    }
}

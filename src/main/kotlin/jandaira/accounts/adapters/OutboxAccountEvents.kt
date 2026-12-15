package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.AccountEvents
import jandaira.accounts.domain.AccountId
import jandaira.events.application.Outbox

/** Tipo do evento e, com o prefixo `jandaira.`, o assunto dele no NATS. */
const val CONFIRMATION_REQUESTED = "accounts.confirmation-requested"

@ApplicationScoped
class OutboxAccountEvents(private val outbox: Outbox) : AccountEvents {
    override fun confirmationRequested(account: AccountId) =
        outbox.record(CONFIRMATION_REQUESTED, itemId = account.value, actorId = account.value)
}

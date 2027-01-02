package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.AccountEvents
import jandaira.accounts.domain.AccountId
import jandaira.events.application.Outbox
import java.util.UUID

/** Tipo do evento: o módulo e o que aconteceu. */
const val CONFIRMATION_REQUESTED = "accounts.confirmation-requested"
const val PASSWORD_RESET_REQUESTED = "accounts.password-reset-requested"
const val ROLE_GRANTED = "accounts.role-granted"
const val PASSWORD_CHANGED = "accounts.password-changed"

@ApplicationScoped
class OutboxAccountEvents(private val outbox: Outbox) : AccountEvents {
    override fun confirmationRequested(account: AccountId) =
        outbox.record(CONFIRMATION_REQUESTED, itemId = account.value, actorId = account.value)

    // Quem pede é o próprio pedido: a coluna não aceita nulo, e a conta diria quem tem conta.
    override fun passwordResetRequested(request: UUID) =
        outbox.record(PASSWORD_RESET_REQUESTED, itemId = request, actorId = request)

    override fun roleGranted(change: UUID, author: AccountId) =
        outbox.record(ROLE_GRANTED, itemId = change, actorId = author.value)

    override fun passwordChanged(request: UUID, account: AccountId) =
        outbox.record(PASSWORD_CHANGED, itemId = request, actorId = account.value)
}

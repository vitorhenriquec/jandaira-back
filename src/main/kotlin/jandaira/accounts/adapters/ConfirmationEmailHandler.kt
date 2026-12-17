package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SendConfirmationEmail
import jandaira.accounts.domain.AccountId
import jandaira.events.application.Event
import jandaira.events.application.EventHandler

/** Envia a mensagem de confirmação pedida pelo evento. O id do evento é o do pedido. */
@ApplicationScoped
class ConfirmationEmailHandler(private val sendConfirmationEmail: SendConfirmationEmail) : EventHandler {
    override val type = CONFIRMATION_REQUESTED

    override fun handle(event: Event) = sendConfirmationEmail.execute(event.id, AccountId(event.itemId))
}

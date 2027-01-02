package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SendPasswordResetCode
import jandaira.events.application.Event
import jandaira.events.application.EventHandler

/** Envia o código pedido pelo evento. O item do evento é o pedido, com ou sem conta. */
@ApplicationScoped
class PasswordResetCodeHandler(private val sendPasswordResetCode: SendPasswordResetCode) : EventHandler {
    override val type = PASSWORD_RESET_REQUESTED

    override fun handle(event: Event) = sendPasswordResetCode.execute(event.itemId)
}

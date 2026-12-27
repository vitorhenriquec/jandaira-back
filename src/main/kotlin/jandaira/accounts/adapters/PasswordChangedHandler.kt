package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SendPasswordChangeNotice
import jandaira.events.application.Event
import jandaira.events.application.EventHandler

/** Avisa por e-mail a dona da conta cuja senha foi trocada. O item do evento é o pedido de código. */
@ApplicationScoped
class PasswordChangedHandler(private val sendPasswordChangeNotice: SendPasswordChangeNotice) : EventHandler {
    override val type = PASSWORD_CHANGED

    override fun handle(event: Event) = sendPasswordChangeNotice.execute(event.itemId)
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SendRoleNotice
import jandaira.events.application.Event
import jandaira.events.application.EventHandler

/** Avisa por e-mail quem ganhou um papel. O item do evento é a linha do histórico. */
@ApplicationScoped
class RoleGrantedHandler(private val sendRoleNotice: SendRoleNotice) : EventHandler {
    override val type = ROLE_GRANTED

    override fun handle(event: Event) = sendRoleNotice.execute(event.itemId)
}

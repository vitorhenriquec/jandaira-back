package jandaira.accounts.application

import jandaira.accounts.domain.RoleChange

/** O histórico dos papéis só cresce (AD-29): nenhuma linha muda nem sai. */
interface RoleHistory {
    fun add(change: RoleChange)
}

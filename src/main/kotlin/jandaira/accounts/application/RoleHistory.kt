package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.RecordedRoleChange
import jandaira.accounts.domain.RoleChange
import java.util.UUID

/** O histórico dos papéis só cresce (AD-29): nenhuma linha muda nem sai. */
interface RoleHistory {
    /** Devolve o identificador da linha, maior que o das anteriores da conta. */
    fun add(change: RoleChange): UUID

    fun find(change: UUID): RecordedRoleChange?

    /** As [count] últimas mudanças da conta, da mais nova para a mais velha. */
    fun latestOf(account: AccountId, count: Int): List<RecordedRoleChange>
}

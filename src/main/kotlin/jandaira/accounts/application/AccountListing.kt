package jandaira.accounts.application

import jandaira.accounts.domain.AccountPage
import jandaira.accounts.domain.AccountQuery

/** A busca nas contas. Quem a implementa busca, filtra, ordena e conta no próprio banco (AD-3). */
interface AccountListing {
    fun find(query: AccountQuery): AccountPage
}

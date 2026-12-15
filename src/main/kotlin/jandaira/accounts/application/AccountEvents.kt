package jandaira.accounts.application

import jandaira.accounts.domain.AccountId

/** O que acontece às contas e outros precisam saber. Grava na mesma transação da mudança. */
interface AccountEvents {
    /**
     * A conta precisa de uma mensagem de confirmação: foi criada pelo formulário ou pediu outra. Quem pede é a própria
     * conta. O link novo invalida o anterior.
     */
    fun confirmationRequested(account: AccountId)
}

package jandaira.accounts.application

import jandaira.accounts.domain.AccountId

/** O que acontece às contas e outros precisam saber. Grava na mesma transação da mudança. */
interface AccountEvents {
    /** A conta foi criada pelo formulário e precisa da mensagem de confirmação. Quem pediu é a própria conta. */
    fun confirmationRequested(account: AccountId)
}

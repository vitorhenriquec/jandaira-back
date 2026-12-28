package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import java.util.UUID

/** O que acontece às contas e outros precisam saber. Grava na mesma transação da mudança. */
interface AccountEvents {
    /**
     * A conta precisa de uma mensagem de confirmação: foi criada pelo formulário ou pediu outra. Quem pede é a própria
     * conta. O link novo invalida o anterior.
     */
    fun confirmationRequested(account: AccountId)

    /**
     * Alguém pediu um código de troca de senha. O evento leva só o id do pedido, com ou sem conta: a conta revelaria
     * na outbox quem tem conta (AD-31).
     */
    fun passwordResetRequested(request: UUID)

    /** O administrador [author] deu um papel. O evento leva só a linha do histórico, [change], que diz qual e a quem. */
    fun roleGranted(change: UUID, author: AccountId)

    /**
     * A senha da conta foi trocada com o código do pedido [request]. O item é o pedido, que guarda a hora: duas trocas
     * são dois avisos.
     */
    fun passwordChanged(request: UUID, account: AccountId)
}

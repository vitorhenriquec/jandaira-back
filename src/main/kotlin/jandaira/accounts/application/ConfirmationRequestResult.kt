package jandaira.accounts.application

import java.time.Duration

/** Como terminou um pedido de "Enviar a mensagem de novo". */
sealed interface ConfirmationRequestResult {
    /** O pedido entrou na outbox; a mensagem sai depois, pelo worker. */
    data object Accepted : ConfirmationRequestResult

    data object AlreadyConfirmed : ConfirmationRequestResult

    /** Houve pedidos demais para o e-mail. A recusa não conta como pedido. */
    class MustWait(val remaining: Duration) : ConfirmationRequestResult
}

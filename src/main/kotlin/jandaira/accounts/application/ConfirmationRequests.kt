package jandaira.accounts.application

import java.time.Instant

/** Mensagens de confirmação pedidas para cada e-mail. O e-mail chega já normalizado. */
interface ConfirmationRequests {
    /** Faz esperar quem pede para o mesmo e-mail até o fim da transação. */
    fun lockUntilCommit(email: String)

    /** Momentos dos últimos pedidos do e-mail, do mais novo para o mais antigo. */
    fun latestOf(email: String, count: Int): List<Instant>

    fun add(email: String, at: Instant)
}

package jandaira.accounts.application

import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import java.time.Instant

/** Os cadastros que contam nos limites da rede. */
interface CountedSignUps {
    /** Faz esperar quem se cadastra ou entra da mesma rede, até o fim da transação. */
    fun lockUntilCommit(network: ClientNetwork)

    /** Momentos dos últimos cadastros da rede que terminaram em [outcome], do mais novo para o mais antigo. */
    fun latestOf(network: ClientNetwork, outcome: CountedSignUp, count: Int): List<Instant>

    fun add(network: ClientNetwork, outcome: CountedSignUp, at: Instant)
}

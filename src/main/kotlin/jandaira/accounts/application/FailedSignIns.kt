package jandaira.accounts.application

import jandaira.accounts.domain.ClientNetwork
import java.time.Instant

/** Entradas erradas. O e-mail chega já normalizado, tenha conta ou não. */
interface FailedSignIns {
    /** Faz esperar quem tenta entrar da mesma rede, ou com o mesmo e-mail, até o fim da transação. */
    fun lockUntilCommit(email: String, network: ClientNetwork)

    /** Momentos dos últimos erros da rede, com qualquer e-mail, do mais novo para o mais antigo. */
    fun latestOf(network: ClientNetwork, count: Int): List<Instant>

    /** Momentos dos últimos erros do e-mail nessa rede, do mais novo para o mais antigo. */
    fun latestOf(email: String, network: ClientNetwork, count: Int): List<Instant>

    fun add(email: String, network: ClientNetwork, at: Instant)

    /** Zera a contagem do e-mail em todas as redes. Os erros continuam valendo para cada rede. */
    fun forget(email: String)
}

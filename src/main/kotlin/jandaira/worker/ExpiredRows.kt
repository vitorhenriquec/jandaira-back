package jandaira.worker

import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import io.quarkus.narayana.jta.QuarkusTransaction
import jakarta.persistence.LockModeType

private const val BATCH_SIZE = 500
private const val LOCK_TIMEOUT_HINT = "jakarta.persistence.lock.timeout"

// No PostgreSQL, vira FOR UPDATE SKIP LOCKED, sem SQL nativo.
private const val SKIP_LOCKED = -2

/**
 * Toma as linhas de [condition] em lotes, cada um em uma transação curta, e entrega cada lote a [clean], que precisa
 * tirá-las da condição. Devolve quantas tomou.
 *
 * Nunca espera por uma trava de outro. "Entrar" e a troca de senha mudam várias linhas do mesmo e-mail: um `delete`
 * comum as travaria em outra ordem, e o PostgreSQL poderia cancelar o pedido da pessoa. A linha pulada fica para a
 * rodada seguinte.
 */
fun <Row : Any> PanacheRepositoryBase<Row, *>.cleanInBatches(
    condition: String,
    vararg parameters: Any,
    clean: (List<Row>) -> Unit,
): Int {
    var cleaned = 0
    do {
        val batch = QuarkusTransaction.requiringNew().call {
            find(condition, *parameters)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .withHint(LOCK_TIMEOUT_HINT, SKIP_LOCKED)
                .page(0, BATCH_SIZE)
                .list()
                .also { if (it.isNotEmpty()) clean(it) }
                .size
        }
        cleaned += batch
    } while (batch == BATCH_SIZE)
    return cleaned
}

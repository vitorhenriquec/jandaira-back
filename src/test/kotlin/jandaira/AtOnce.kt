package jandaira

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** Todos os pedidos saem juntos, cada um na própria linha de execução. */
fun <T> atOnce(count: Int, action: (Int) -> T): List<T> {
    val start = CountDownLatch(1)
    Executors.newFixedThreadPool(count).use { threads ->
        val answers = List(count) { index -> threads.submit(Callable { start.await(); action(index) }) }
        start.countDown()
        return answers.map { it.get() }
    }
}

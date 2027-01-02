package jandaira.events.application

/**
 * Quem trata os eventos de um [type], no módulo dono dele (AD-34). Cada tipo tem um só. Pode receber o mesmo
 * evento mais de uma vez, então confere no PostgreSQL se o trabalho já foi feito. Se falha, lança o erro, e o
 * evento volta mais tarde.
 */
interface EventHandler {
    val type: String

    fun handle(event: Event)
}

package jandaira.worker

import org.jboss.logging.Logger

/**
 * Avisa quando um serviço de fora passa a falhar e quando volta, sem repetir o aviso a cada tentativa.
 * O motivo sai só com o tipo do erro: a mensagem dele pode trazer um endereço de e-mail.
 */
class OutageLog(private val log: Logger, private val service: String) {
    @Volatile
    private var failing = false

    fun failed(error: Exception) {
        if (!failing) log.warnf("%s fora do ar (%s); nova tentativa em seguida", service, error.javaClass.name)
        failing = true
    }

    fun succeeded() {
        if (failing) log.infof("%s voltou", service)
        failing = false
    }
}

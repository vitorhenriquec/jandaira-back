package jandaira.events.application

interface EventPublisher {
    /** Verdadeiro só depois de o JetStream confirmar que guardou. Falso se ele recusou ou não respondeu. */
    fun publish(event: Event): Boolean
}

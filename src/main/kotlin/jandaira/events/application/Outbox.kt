package jandaira.events.application

import java.util.UUID

/** Onde a API grava os eventos, na mesma transação da mudança. A API nunca fala com o NATS. */
interface Outbox {
    fun record(type: String, itemId: UUID, actorId: UUID)
}

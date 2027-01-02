package jandaira.events.application

import java.util.UUID

/** Onde a API grava os eventos, na mesma transação da mudança. Só o worker os trata. */
interface Outbox {
    fun record(type: String, itemId: UUID, actorId: UUID)
}

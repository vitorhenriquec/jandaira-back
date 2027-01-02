package jandaira.events.application

import java.util.UUID

/**
 * Algo que mudou, como sai da outbox. Leva só o tipo, o item e a conta que fez a mudança (AD-3), nunca nome,
 * e-mail ou texto. O [id] segue a ordem do tempo (UUIDv7) e identifica o pedido para quem o trata.
 */
class Event(val id: UUID, val type: String, val itemId: UUID, val actorId: UUID)

/** Um evento que este worker tomou para tratar, na tentativa número [attempt] (a primeira é 1). */
class ClaimedEvent(val event: Event, val attempt: Int)

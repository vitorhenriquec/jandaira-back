package jandaira.events.application

import java.util.UUID

/** Stream único do JetStream, que guarda os eventos por 14 dias (AD-34). */
const val EVENT_STREAM = "JANDAIRA"

/** Assunto do evento no NATS: o módulo e o tipo, como `jandaira.accounts.confirmation-requested`. */
fun subjectOf(type: String) = "jandaira.$type"

/**
 * Algo que mudou, como sai da outbox. Leva só o tipo, o item e a conta que fez a mudança (AD-3), nunca nome,
 * e-mail ou texto. O [id] segue a ordem do tempo (UUIDv7) e identifica a mensagem no NATS.
 */
class Event(val id: UUID, val type: String, val itemId: UUID, val actorId: UUID)

package jandaira.events.application

import java.time.Duration

/** Por quanto tempo o evento tratado fica na outbox, para poder ser reprocessado (AD-34). O não tratado não tem prazo. */
val HANDLED_EVENT_RETENTION: Duration = Duration.ofDays(14)

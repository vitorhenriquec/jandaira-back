package jandaira.samples.application

import io.nats.client.Connection

/** Publica no NATS fora dos adaptadores, de propósito, para `ArchitectureTest` provar que a regra reprova. */
class ApplicationClassUsingNats(val queue: Connection)

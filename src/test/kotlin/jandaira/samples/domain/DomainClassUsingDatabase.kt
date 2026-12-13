package jandaira.samples.domain

import java.sql.Connection

/** Viola de propósito a camada de domínio, para `ArchitectureTest` provar que a regra reprova. */
class DomainClassUsingDatabase(val database: Connection)

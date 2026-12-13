package jandaira.samples.domain

import javax.sql.DataSource

/** Viola de propósito a camada de domínio, para `ArchitectureTest` provar que a regra reprova. */
class DomainClassUsingDatabase(val database: DataSource)

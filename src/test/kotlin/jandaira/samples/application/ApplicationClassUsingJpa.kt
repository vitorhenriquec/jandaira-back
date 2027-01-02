package jandaira.samples.application

import jakarta.persistence.EntityManager

/** Viola de propósito a camada de aplicação, para `ArchitectureTest` provar que a regra reprova. */
class ApplicationClassUsingJpa(val database: EntityManager)

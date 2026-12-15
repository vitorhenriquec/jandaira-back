package jandaira.samples.adapters

import jakarta.persistence.EntityManager

/** Escreve SQL nativo fora da trava, de propósito, para `ArchitectureTest` provar que a regra reprova. */
class AdapterUsingNativeSql(private val database: EntityManager) {
    fun count(): Long = database.createNativeQuery("SELECT count(*) FROM accounts.accounts", Long::class.javaObjectType).singleResult
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.EntityManager
import java.nio.ByteBuffer

// O único SQL nativo, conferido por ArchitectureTest: o ORM não conhece a trava. A função devolve void, que o Hibernate não sabe ler.
private const val LOCK = "SELECT true FROM pg_advisory_xact_lock(?1)"

/** Faz esperar até o fim da transação quem conta com o mesmo HMAC: pedidos juntos não passam do limite. */
@ApplicationScoped
class AttemptLock(private val entityManager: EntityManager) {
    /** Trava na ordem recebida. Quem trava mais de um usa sempre a mesma ordem, ou dois pedidos esperariam um pelo outro. */
    fun lockUntilCommit(vararg hmacs: ByteArray) = hmacs.forEach { hmac ->
        entityManager.createNativeQuery(LOCK, Boolean::class.javaObjectType)
            .setParameter(1, ByteBuffer.wrap(hmac).getLong())
            .singleResult
    }
}

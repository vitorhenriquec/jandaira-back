package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.FailedSignIns
import jandaira.accounts.domain.ClientNetwork
import java.time.Instant

private val NEWEST_FIRST = Sort.descending("failedAt")

@ApplicationScoped
class PanacheFailedSignIns(
    private val entities: FailedSignInEntities,
    private val hmac: AccountHmac,
    private val lock: AttemptLock,
) : FailedSignIns {
    // Sempre a rede antes do e-mail: em ordens diferentes, dois pedidos poderiam esperar um pelo outro para sempre.
    override fun lockUntilCommit(email: String, network: ClientNetwork) =
        lock.lockUntilCommit(hmac.of(network), hmac.of(email))

    override fun latestOf(network: ClientNetwork, count: Int) =
        latest(count, "networkHmac = ?1", hmac.of(network))

    override fun latestOf(email: String, network: ClientNetwork, count: Int) =
        latest(count, "emailHmac = ?1 and networkHmac = ?2", hmac.of(email), hmac.of(network))

    override fun add(email: String, network: ClientNetwork, at: Instant) =
        entities.persist(FailedSignInEntity(hmac.of(network), hmac.of(email), at))

    override fun forget(email: String) {
        entities.update("emailHmac = null where emailHmac = ?1", hmac.of(email))
    }

    private fun latest(count: Int, condition: String, vararg hmacs: ByteArray): List<Instant> =
        entities.find(condition, NEWEST_FIRST, *hmacs).project(FailedAt::class.java).page(0, count).list()
            .map { it.failedAt }
}

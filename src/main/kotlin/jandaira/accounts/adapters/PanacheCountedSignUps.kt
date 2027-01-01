package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.CountedSignUps
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import java.time.Instant

private val NEWEST_FIRST = Sort.descending("countedAt")

@ApplicationScoped
class PanacheCountedSignUps(
    private val entities: CountedSignUpEntities,
    private val hmac: AccountHmac,
    private val lock: AttemptLock,
) : CountedSignUps {
    override fun lockUntilCommit(network: ClientNetwork) = lock.lockUntilCommit(hmac.of(network))

    override fun latestOf(network: ClientNetwork, outcome: CountedSignUp, count: Int): List<Instant> =
        entities.find("networkHmac = ?1 and outcome = ?2", NEWEST_FIRST, hmac.of(network), outcome.name)
            .project(CountedAt::class.java).page(0, count).list().map { it.countedAt }

    override fun add(network: ClientNetwork, outcome: CountedSignUp, at: Instant) =
        entities.persist(CountedSignUpEntity(hmac.of(network), outcome.name, at))
}

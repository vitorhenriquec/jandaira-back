package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ConfirmationRequests
import java.time.Instant

private val NEWEST_FIRST = Sort.descending("requestedAt")

@ApplicationScoped
class PanacheConfirmationRequests(
    private val entities: ConfirmationRequestEntities,
    private val hmac: AccountHmac,
    private val lock: AttemptLock,
) : ConfirmationRequests {
    override fun lockUntilCommit(email: String) = lock.lockUntilCommit(hmac.of(email))

    override fun latestOf(email: String, count: Int): List<Instant> =
        entities.find("emailHmac = ?1", NEWEST_FIRST, hmac.of(email)).project(RequestedAt::class.java)
            .page(0, count).list().map { it.requestedAt }

    override fun add(email: String, at: Instant) = entities.persist(ConfirmationRequestEntity(hmac.of(email), at))
}

package jandaira.accounts.adapters

import io.quarkus.panache.common.Sort
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.FailedSignIns
import jandaira.accounts.domain.ClientNetwork
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.nio.ByteBuffer
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val HMAC_ALGORITHM = "HmacSHA256"

// O único SQL nativo, conferido por ArchitectureTest: o ORM não conhece a trava. A função devolve void, que o Hibernate não sabe ler.
private const val LOCK = "SELECT true FROM pg_advisory_xact_lock(?1)"
private val NEWEST_FIRST = Sort.descending("failedAt")

/** Com HMAC, e não só um resumo: sem a chave, ninguém descobre e-mails nem endereços testando um por um. */
@ApplicationScoped
class PanacheFailedSignIns(
    private val entities: FailedSignInEntities,
    @ConfigProperty(name = "contas.chave-hmac") key: String,
) : FailedSignIns {
    private val secretKey = SecretKeySpec(key.toByteArray(), HMAC_ALGORITHM)

    // Sempre a rede antes do e-mail: em ordens diferentes, dois pedidos poderiam esperar um pelo outro para sempre.
    override fun lockUntilCommit(email: String, network: ClientNetwork) =
        listOf(hmacOf(network), hmacOf(email)).forEach { hmac ->
            entities.getEntityManager().createNativeQuery(LOCK, Boolean::class.javaObjectType)
                .setParameter(1, ByteBuffer.wrap(hmac).getLong())
                .singleResult
        }

    override fun latestOf(network: ClientNetwork, count: Int) =
        latest(count, "networkHmac = ?1", hmacOf(network))

    override fun latestOf(email: String, network: ClientNetwork, count: Int) =
        latest(count, "emailHmac = ?1 and networkHmac = ?2", hmacOf(email), hmacOf(network))

    override fun add(email: String, network: ClientNetwork, at: Instant) =
        entities.persist(FailedSignInEntity(hmacOf(network), hmacOf(email), at))

    override fun forget(email: String) {
        entities.update("emailHmac = null where emailHmac = ?1", hmacOf(email))
    }

    private fun latest(count: Int, condition: String, vararg hmacs: ByteArray): List<Instant> =
        entities.find(condition, NEWEST_FIRST, *hmacs).project(FailedAt::class.java).page(0, count).list()
            .map { it.failedAt }

    // O prefixo impede que um e-mail e uma rede com os mesmos bytes tenham o mesmo HMAC.
    private fun hmacOf(email: String) = hmac("email:", email.toByteArray())

    private fun hmacOf(network: ClientNetwork) = hmac("network:", network.prefix)

    private fun hmac(prefix: String, content: ByteArray): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).apply { init(secretKey) }.doFinal(prefix.toByteArray() + content)
}

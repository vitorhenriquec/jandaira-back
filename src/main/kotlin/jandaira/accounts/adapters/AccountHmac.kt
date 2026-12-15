package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.ClientNetwork
import org.eclipse.microprofile.config.inject.ConfigProperty
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val HMAC_ALGORITHM = "HmacSHA256"

/**
 * Com HMAC, e não só um resumo: sem a chave, ninguém descobre e-mails nem endereços testando um por um.
 * Todas as contagens da conta usam esta chave, para o mesmo e-mail dar o mesmo HMAC em todas.
 */
@ApplicationScoped
class AccountHmac(@ConfigProperty(name = "contas.chave-hmac") key: String) {
    private val secretKey = SecretKeySpec(key.toByteArray(), HMAC_ALGORITHM)

    // O prefixo impede que um e-mail e uma rede com os mesmos bytes tenham o mesmo HMAC.
    fun of(email: String) = hmac("email:", email.toByteArray())

    fun of(network: ClientNetwork) = hmac("network:", network.prefix)

    private fun hmac(prefix: String, content: ByteArray): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).apply { init(secretKey) }.doFinal(prefix.toByteArray() + content)
}

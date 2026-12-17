package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.domain.ResetCode
import org.eclipse.microprofile.config.inject.ConfigProperty
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val HMAC_ALGORITHM = "HmacSHA256"

/**
 * HMAC do código de troca de senha, com chave própria do OpenBao (AD-31): com só 6 números, um resumo sem chave se
 * descobriria testando o milhão de códigos. O e-mail entra junto, para o código valer só para ele.
 */
@ApplicationScoped
class ResetCodeHmac(@ConfigProperty(name = "contas.chave-hmac-codigo") key: String) {
    private val secretKey = SecretKeySpec(key.toByteArray(), HMAC_ALGORITHM)

    /** [email] chega já normalizado. */
    fun of(email: String, code: ResetCode): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).apply { init(secretKey) }.doFinal("reset-code:$email:${code.value}".toByteArray())
}

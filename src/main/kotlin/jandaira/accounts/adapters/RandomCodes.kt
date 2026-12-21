package jandaira.accounts.adapters

import jandaira.accounts.domain.RESET_CODE_LENGTH
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private const val CODE_BYTES = 32
private const val SIX_DIGITS = 1_000_000

/**
 * Códigos de 256 bits, como o da sessão, o do link de confirmação e o da permissão de troca de senha, em Base64 que
 * cabe em cookie e endereço. E o código de 6 números da troca de senha.
 */
internal object RandomCodes {
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(CODE_BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** De 000000 a 999999, todos com a mesma chance. Sem String.format, que escreveria os números do idioma da JVM. */
    fun sixDigits(): String = random.nextInt(SIX_DIGITS).toString().padStart(RESET_CODE_LENGTH, '0')

    // SHA-256 basta: o código é aleatório e longo, então ninguém o descobre por tentativas, como faria com uma senha.
    fun hash(code: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
}

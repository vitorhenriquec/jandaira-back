package jandaira.accounts.adapters

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private const val CODE_BYTES = 32

/** Códigos de 256 bits, como o da sessão e o do link de confirmação, em Base64 que cabe em cookie e endereço. */
internal object RandomCodes {
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(CODE_BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // SHA-256 basta: o código é aleatório e longo, então ninguém o descobre por tentativas, como faria com uma senha.
    fun hash(code: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
}

package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.PasswordHasher
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordHash
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Semaphore

// Mínimo recomendado pela OWASP para Argon2id.
private const val MEMORY_IN_KIB = 19 * 1024
private const val PASSES = 2
private const val LANES = 1
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32

// Cada cálculo ocupa 19 MiB; sem esta fila, muitos cadastros juntos derrubariam a API por falta de memória.
private const val MAXIMUM_AT_ONCE = 4

@ApplicationScoped
class Argon2PasswordHasher : PasswordHasher {
    private val random = SecureRandom()
    private val slots = Semaphore(MAXIMUM_AT_ONCE)

    override fun hash(password: Password): PasswordHash {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        slots.acquire()
        try {
            return PasswordHash(encode(salt, calculate(password, salt)))
        } finally {
            slots.release()
        }
    }

    private fun calculate(password: Password, salt: ByteArray): ByteArray {
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_IN_KIB).withIterations(PASSES).withParallelism(LANES)
            .withSalt(salt).build()
        val generator = Argon2BytesGenerator().apply { init(parameters) }
        return ByteArray(HASH_BYTES).also { generator.generateBytes(password.toByteArray(), it) }
    }

    /** Formato padrão do Argon2, que leva junto os parâmetros: dá para aumentá-los sem invalidar senhas antigas. */
    private fun encode(salt: ByteArray, hash: ByteArray): String {
        val base64 = Base64.getEncoder().withoutPadding()
        return listOf(
            "", "argon2id", "v=${Argon2Parameters.ARGON2_VERSION_13}", "m=$MEMORY_IN_KIB,t=$PASSES,p=$LANES",
            base64.encodeToString(salt), base64.encodeToString(hash),
        ).joinToString("$")
    }
}

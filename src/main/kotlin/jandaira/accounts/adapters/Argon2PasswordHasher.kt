package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.PasswordHasher
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.PasswordHash
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Semaphore

// Mínimo recomendado pela OWASP para Argon2id.
private const val MEMORY_IN_KIB = 19 * 1024
private const val PASSES = 2
private const val LANES = 1
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32

// Cada cálculo ocupa 19 MiB; sem esta fila, muitos pedidos juntos derrubariam a API por falta de memória.
private const val MAXIMUM_AT_ONCE = 4

private val ENCODED_HASH = Regex("""[$]argon2id[$]v=(\d+)[$]m=(\d+),t=(\d+),p=(\d+)[$]([^$]+)[$]([^$]+)""")

@ApplicationScoped
class Argon2PasswordHasher : PasswordHasher {
    private val random = SecureRandom()
    private val slots = Semaphore(MAXIMUM_AT_ONCE)

    // Sorteado, e não calculado: nenhuma senha conhecida o produz.
    override val decoyHash = PasswordHash(encode(randomBytes(SALT_BYTES), randomBytes(HASH_BYTES)))

    override fun hash(password: Password): PasswordHash {
        val salt = randomBytes(SALT_BYTES)
        return PasswordHash(encode(salt, calculate(password.toByteArray(), currentParameters(salt), HASH_BYTES)))
    }

    /** Usa os parâmetros guardados no resumo, que podem ser mais antigos que os atuais. */
    override fun matches(attempt: PasswordAttempt, hash: PasswordHash): Boolean {
        val match = ENCODED_HASH.matchEntire(hash.encoded) ?: error("O resumo de senha guardado não é Argon2id")
        val (version, memoryInKib, passes, lanes, salt, expectedText) = match.destructured
        val expected = Base64.getDecoder().decode(expectedText)
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(version.toInt())
            .withMemoryAsKB(memoryInKib.toInt()).withIterations(passes.toInt()).withParallelism(lanes.toInt())
            .withSalt(Base64.getDecoder().decode(salt)).build()
        // Compara em tempo constante: parar na primeira diferença contaria quanto já está certo.
        return MessageDigest.isEqual(expected, calculate(attempt.toByteArray(), parameters, expected.size))
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    private fun currentParameters(salt: ByteArray): Argon2Parameters =
        Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_IN_KIB).withIterations(PASSES).withParallelism(LANES)
            .withSalt(salt).build()

    private fun calculate(password: ByteArray, parameters: Argon2Parameters, size: Int): ByteArray {
        slots.acquire()
        try {
            val generator = Argon2BytesGenerator().apply { init(parameters) }
            return ByteArray(size).also { generator.generateBytes(password, it) }
        } finally {
            slots.release()
        }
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

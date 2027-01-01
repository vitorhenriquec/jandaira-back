package jandaira.accounts.adapters

import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.PasswordHash
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class Argon2PasswordHasherTest {
    private val hasher = Argon2PasswordHasher()

    @Test
    fun `only the same password matches`() {
        val hash = hasher.hash(password("Bola#73fim"))

        assertTrue(hasher.matches(PasswordAttempt("Bola#73fim"), hash))
        listOf("Bola#73fin", "bola#73fim", "Bola#73fim ", "curta", "").forEach {
            assertFalse(hasher.matches(PasswordAttempt(it), hash), it)
        }
    }

    @Test
    fun `an accented password matches however the device writes it`() {
        val hash = hasher.hash(password("Bolaé#73 fim"))
        assertTrue(hasher.matches(PasswordAttempt("Bolaé#73 fim"), hash))
    }

    @Test
    fun `checks with the parameters kept in the hash, not with the current ones`() {
        val old = PasswordHash(encodeWithOldParameters("Bola#73fim"))
        assertTrue(hasher.matches(PasswordAttempt("Bola#73fim"), old))
        assertFalse(hasher.matches(PasswordAttempt("Bola#73fin"), old))
    }

    @Test
    fun `the decoy costs the same as a real hash and stays the same`() {
        val real = hasher.hash(password("Bola#73fim")).encoded.split('$')
        val decoy = hasher.decoyHash.encoded.split('$')

        assertEquals(real.take(4), decoy.take(4))
        assertEquals(real.map { it.length }, decoy.map { it.length })
        assertEquals(hasher.decoyHash.encoded, hasher.decoyHash.encoded)
        assertFalse(hasher.matches(PasswordAttempt("Bola#73fim"), hasher.decoyHash))
    }

    @Test
    fun `an unreadable hash is a failure that does not show the hash`() {
        val failure = assertThrows(IllegalStateException::class.java) {
            hasher.matches(PasswordAttempt("Bola#73fim"), PasswordHash("resumo-estragado"))
        }
        assertFalse(failure.message.orEmpty().contains("estragado"))
    }

    private fun password(text: String) = (Password.check(text) as Accepted).value

    private fun encodeWithOldParameters(password: String): String {
        val salt = ByteArray(16) { it.toByte() }
        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(64).withIterations(1).withParallelism(1).withSalt(salt).build(),
        )
        val hash = ByteArray(24).also { generator.generateBytes(password.toByteArray(), it) }
        val base64 = Base64.getEncoder().withoutPadding()
        return "\$argon2id\$v=19\$m=64,t=1,p=1\$${base64.encodeToString(salt)}\$${base64.encodeToString(hash)}"
    }
}
